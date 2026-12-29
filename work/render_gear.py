"""Second offline test scene for the live outline filter in scan mode."""
from pathlib import Path
here=Path(__file__).resolve().parent
exec((here/'render_card.py').read_text('utf8').split("S.render.filepath=")[0])
cx,cy=54,-2.2
brass=surf('anodized gold',(.82,.378,.057),.34,.83,6)
steel=surf('satin',(.55,.65,.73),.33,.8,7)
def ringmesh(outline,rin,z0,z1,material):
    vs=[];faces=[]
    for z in [z0,z1]:
        for radius,a in outline:
            vs.extend([(cx+r*cos(a),cy+r*sin(a),z) for r in (radius,rin)])
    L=len(outline)*2
    for i in range(0,L,2):
        j=(i+2)%L
        faces.extend([(i,i+1,j+1,j),(i+L,j+L,j+1+L,i+1+L),(i,j,j+L,i+L),(i+1,i+1+L,j+1+L,j+1)])
    me=b.data.meshes.new('wheel');me.from_pydata(vs,[],faces);me.update()
    ob=b.data.objects.new('wheel',me);S.collection.objects.link(ob);ob.data.materials.append(material);return ob
outline=[(r,(i+s)*2*pi/20) for i in range(20) for r,s in [(19,0),(19,.13),(20.8,.195),(23.1,.322),(23.1,.586),(20.8,.71),(19,.785)]]
wheel=ringmesh(outline,4,0,5.2,steel)
def bevel(ob,w):
    md=ob.modifiers.new('finish','BEVEL');md.width=w;md.segments=4;md.limit_method='ANGLE'
    ob.modifiers.new('normal','WEIGHTED_NORMAL')
for j in range(6):
    a=j*pi/3+.21
    b.ops.mesh.primitive_cylinder_add(vertices=48,radius=4.45,depth=12,location=(cx+12.1*cos(a),cy+12.1*sin(a),3))
    hole=b.context.object
    mod=wheel.modifiers.new('lightening','BOOLEAN');mod.object=hole;mod.operation='DIFFERENCE'
    b.context.view_layer.objects.active=wheel;b.ops.object.modifier_apply(modifier=mod.name);b.data.objects.remove(hole,do_unlink=True)
bevel(wheel,.35)
for r,i,m,h,bv in [(7.26,4,brass,8,.34),(4.7,3.7,black,8.25,.09),(18,17.4,brass,5.45,.11)]:
    bevel(ringmesh([(r,j*2*pi/96) for j in range(96)],i,5.21,h,m),bv)
S.render.image_settings.file_format='JPEG';S.render.image_settings.quality=96
S.render.filepath=str(root/'android/app/src/main/assets/bench.jpg')
b.ops.render.render(write_still=True)
