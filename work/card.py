"""80 mm card. Flat rear on print bed, no hardware. Units mm."""
from pathlib import Path
import sys
here=Path(__file__).resolve().parent
sys.path.insert(0,str(here/'deps'))
from math import sin,cos,pi
import numpy as np,trimesh
from manifold3d import Manifold as M
scale=80/138
width=68*scale
spacing=104*scale
label=30*scale
pocket=label+.45
xmark=17*scale
def points(cx,cy,w,h,r,angle=0):
    for i,(a,b) in enumerate(((1,1),(-1,1),(-1,-1),(1,-1))):
        for t in np.linspace(i*pi/2,(i+1)*pi/2,17):
            x=a*(w*.5-r)+r*cos(t);y=b*(h*.5-r)+r*sin(t)
            yield(cx+x*cos(angle)-y*sin(angle),cy+x*sin(angle)+y*cos(angle))
def prism(x,y,w,h,r,levels,angle=0):
    return M.hull_points([(xx,yy,z) for z,s in levels for xx,yy in points(x,y,w-2*s,h-2*s,max(.05,r-s),angle)])
def card():
    body=prism(0,0,width,80,2.25,[(0,.27),(.32,0),(1.8,0),(2,.14)])
    for sign in [1,-1]:
        body-=prism(xmark,sign*spacing/2,pocket,pocket,.56,[(1.6,0),(2.6,0)])
    # A shallow orientation mark on the left of the top label.
    for dx,rot in [(-1.53,.81),(1.53,-.81)]:
        body-=prism(-xmark+dx,32.1,5.66,1.16,.55,[(1.6,.04),(2.2,0)],rot)
    body-=prism(-xmark,29.7,3.68,1.06,.5,[(1.6,.04),(2.2,0)])
    geom=body.simplify(.00001).to_mesh()
    return trimesh.Trimesh(geom.vert_properties[:,:3],geom.tri_verts,process=True,validate=True)
if __name__=='__main__':
    out=here.parent/'outputs';out.mkdir(exist_ok=True)
    dest=out/'Prism-Card-80mm.stl'
    card().export(dest)
    m=trimesh.load(dest,force='mesh')
    assert m.is_volume and m.is_watertight and m.is_winding_consistent and m.body_count==1 and m.euler_number==2
    assert np.allclose(m.extents,[width,80,2])
    sec=m.section([0,0,1],[0,0,1.7]).discrete
    spots=sorted([list(((p.max(0)+p.min(0))/2)[:2]) for p in sec if np.allclose((p.max(0)-p.min(0))[:2],[pocket,pocket])],key=lambda a:a[1])
    assert np.allclose(spots,[[xmark,-spacing/2],[xmark,spacing/2]])
    assert len(m.section([0,0,1],[0,0,1.5]).discrete)==1
    print('mesh',m.extents,'mm; faces',len(m.faces),'volume mm3',m.volume,'label',label,'bed',pocket,'centres',spots)
