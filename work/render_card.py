import bpy as b,os,math,random
from mathutils import Vector,Matrix
from pathlib import Path
from math import sin,cos,pi,radians
root=Path(__file__).resolve().parent
out=root.parent/'outputs'
b.ops.wm.read_factory_settings(use_empty=True)
S=b.context.scene
S.render.engine='CYCLES'
S.cycles.samples=13;S.cycles.use_denoising=True;S.cycles.max_bounces=4
S.render.resolution_x=2304;S.render.resolution_y=1232;S.render.resolution_percentage=100
S.render.image_settings.file_format='PNG';S.render.image_settings.color_mode='RGB'
S.view_settings.view_transform='AgX';S.view_settings.look='AgX - Medium High Contrast'
S.world=b.data.worlds.new('studio');S.world.use_nodes=True
S.world.node_tree.nodes.get('Background').inputs[0].default_value=(.43,.55,.72,1)
S.world.node_tree.nodes.get('Background').inputs[1].default_value=.42
def surf(n,col,rough=.5,metal=.0,grain=False):
    m=b.data.materials.new(n);m.use_nodes=True
    nt=m.node_tree;pr=nt.nodes.get('Principled BSDF')
    pr.inputs['Base Color'].default_value=(*col,1);pr.inputs['Roughness'].default_value=rough;pr.inputs['Metallic'].default_value=metal
    if grain:
        tc=nt.nodes.new('ShaderNodeTexCoord');no=nt.nodes.new('ShaderNodeTexNoise');no.inputs['Scale'].default_value=grain;no.inputs['Detail'].default_value=3.2
        bu=nt.nodes.new('ShaderNodeBump');bu.inputs['Strength'].default_value=.5;bu.inputs['Distance'].default_value=.085
        nt.links.new(tc.outputs['Object'],no.inputs[0]);nt.links.new(no.outputs[0],bu.inputs['Height']);nt.links.new(bu.outputs[0],pr.inputs['Normal'])
    return m
def obj(m,bevel=0):
    o=b.context.object;o.data.materials.append(m)
    if bevel:
        md=o.modifiers.new('roundover','BEVEL');md.width=bevel;md.segments=4;md.limit_method='ANGLE'
        o.modifiers.new('normal','WEIGHTED_NORMAL')
    return o
def cube(c,d,m,bevel=0,ang=0):
    verts=[(i*d[0]/2,j*d[1]/2,k*d[2]/2) for k in (-1,1) for i,j in [(-1,-1),(1,-1),(1,1),(-1,1)]]
    faces=[(0,3,2,1),(4,5,6,7),(0,1,5,4),(1,2,6,5),(2,3,7,6),(3,0,4,7)]
    mesh=b.data.meshes.new('prism');mesh.from_pydata(verts,[],faces);mesh.update()
    o=b.data.objects.new('part',mesh);S.collection.objects.link(o);o.location=c;o.rotation_euler.z=ang;o.data.materials.append(m)
    if bevel:
        md=o.modifiers.new('roundover','BEVEL');md.width=bevel;md.segments=4
        o.modifiers.new('normal','WEIGHTED_NORMAL')
    return o
def light(pos,target,power,sz,color):
    b.ops.object.light_add(type='AREA',location=pos)
    ob=b.context.object;ob.data.energy=power;ob.data.shape='DISK';ob.data.size=sz;ob.data.color=color
    ob.rotation_euler=(Vector(target)-ob.location).to_track_quat('-Z','Y').to_euler()
black=surf('graphite',(.013,.017,.025),.38,.16,3.2)
desk=surf('mat',(.077,.108,.14),.78,0,2)
line=surf('grid',(.109,.151,.184),.78)
dark=surf('groove',(.047,.069,.097),.69)
alloy=surf('anodized',(.41,.44,.46),.24,.83,4)
orange=surf('tangerine',(.93,.262,.033),.44,.12,2)
paper=surf('edge',(.84,.845,.857),.64)
b.ops.wm.stl_import(filepath=str(out/'Prism-Card-80mm.stl'))
handle=obj(black,.095)
for y,k in [(104*40/138,'0'),(-104*40/138,'1')]:
    m=surf('print',(.92,.92,.925),.71)
    nt=m.node_tree;tex=nt.nodes.new('ShaderNodeTexImage');tex.image=b.data.images.load(str(root/'v2tests'/('tag-609.6-'+k+'.png')))
    nt.links.new(tex.outputs[0],nt.nodes.get('Principled BSDF').inputs['Base Color'])
    nt.nodes.get('Principled BSDF').inputs["Specular IOR Level"].default_value=.12
    cube((17*80/138,y,1.665),(30*80/138,30*80/138,.13),paper,.06)
    b.ops.mesh.primitive_plane_add(size=1,location=(17*80/138,y,1.74));o=obj(m);o.scale=(30*80/138,30*80/138,1)
cube((0,0,-6),(1200,1200,12),desk)
for i in range(-10,18):
    for k in range(2):
        z=i*20+8
        cube((z,0,.002) if k==0 else (0,z,.002),(.16,1000,.004) if k==0 else (1000,.16,.004),line if i%5 else dark)
        for j in range(-6,7):
            if k==0:
                for dx,dy in [(.44,2.75),(2.75,.44)]:cube((z,j*20+8,.008),(dx,dy,.006),line)
# Orange mechanical pencil resting on the edge of the cutting mat
ang=.53
def barrel(x1,x2,r,m,r2=None):
    c=(x1+x2)/2
    b.ops.mesh.primitive_cone_add(vertices=48,radius1=r,radius2=r if r2 is None else r2,depth=x2-x1,location=(202+cos(ang)*c,-39+sin(ang)*c,5.45),rotation=(0,pi/2,ang))
    obj(m,.095)
barrel(-68,-66,.43,black)
barrel(-66,-58,.8,alloy,4.45)
barrel(-58,-55,4.55,black)
barrel(-55,-26,5,alloy)
for j in range(12):barrel(-54+j*2.4,-53.48+j*2.4,5.1,dark)
barrel(-26,-22,4.58,black);barrel(-22,74,5.45,orange);barrel(74,79,5.7,alloy);barrel(79,86,4,black)
# Slim machined ruler at the edge
ang=-.255
def bar2(x,y,z,dx,dy,dz,m,bv=0):
    cube((76+cos(ang)*x-sin(ang)*y,90+sin(ang)*x+cos(ang)*y,z),(dx,dy,dz),m,bv,ang)
bar2(0,0,1.4,231,25,2.8,alloy,.55)
for i in range(-110,111,2):
    l=8 if i%10==0 else 5 if i%5==0 else 3
    bar2(i,-12.4+l*.5,2.81,.2,l,.025,black)
bar2(0,3,2.81,222,.3,.025,black)
# Soft pools of daylight
light((-140,-110,360),(0,0,0),900000,150,(1,.86,.7))
light((120,230,140),(24,0,0),940000,150,(.63,.83,1.))
light((360,-130,310),(0,0,4),220000,235,(.86,.91,1.))
b.ops.object.camera_add(location=(16,-49,197));camera=b.context.object
camera.data.clip_end=3000;camera.data.clip_start=1;camera.data.lens=26.25;camera.data.sensor_width=36
S.camera=camera
z=(camera.location-Vector((59,0,2))).normalized();x=Vector((1,0,0));x=(x-z*z.dot(x)).normalized();y=z.cross(x)
a=.119;camera.rotation_euler=Matrix([x*cos(a)-y*sin(a),x*sin(a)+y*cos(a),z]).transposed().to_euler()
S.render.filepath=str(root/'android/app/src/main/assets/studio.png')
b.ops.render.render(write_still=True)
