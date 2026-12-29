from probe import *
from math import sin,cos
api.create_track.restype=ct.c_void_p
api.free_track.argtypes=[ct.c_void_p]
api.track_pair.argtypes=[ct.c_void_p,ct.c_void_p,ct.c_int,ct.c_int,ct.c_int,ct.c_double,ct.c_double,ct.c_void_p]
def pose(img,f,t=1,track=None):
    m,o=find(img); q=np.zeros(9,'f')
    k=track or api.create_track()
    ret=api.track_pair(k,o.ctypes.data,m,img.shape[1],img.shape[0],f,t,q.ctypes.data)
    if not track:api.free_track(k)
    return m,ret,q
if __name__=='__main__':
    if (root/'android/app/src/main/assets/studio.png').exists():
        src=c.imread(str(root/'android/app/src/main/assets/studio.png'))
        print(find(src));print(pose(src,src.shape[1]*26.25/36))
    # Procedural targets in pinhole cameras with a known pose, small noise and blur.
    tex=np.full((1104,544),30,'uint8')
    for j in range(2):
        y=16+j*832
        tex[y:y+240,288:528]=c.resize(c.imread(str(root/f'v2tests/tag-203.2-{j}.png'),0),(240,240),interpolation=c.INTER_LINEAR)
    w,h=1280,720;f=945
    cam=np.array([[f,0,w/2],[0,f,h/2],[0,0,1.]])
    def points(x0,x1,y0,y1):return np.array([[x0,y0,0],[x1,y0,0],[x1,y1,0],[x0,y1,0]],'f')
    def gen(tilt,yaw,roll,z):
        a,b,d=np.deg2rad([tilt,yaw,roll])
        r=np.array([[cos(d),-sin(d),0],[sin(d),cos(d),0],[0,0,1]])@np.array([[cos(b),0,sin(b)],[0,1,0],[-sin(b),0,cos(b)]])@np.array([[1,0,0],[0,cos(a),-sin(a)],[0,sin(a),cos(a)]])
        def p(xy):return c.projectPoints(xy,r,np.array([-z*.14,0,z],float),cam,None)[0][:,0]
        mat=c.getPerspectiveTransform(points(0,544,0,1104)[:,:2].copy(),p(points(-51,17,-69,69)))
        img=c.warpPerspective(tex,mat,(w,h),borderValue=150)
        return c.GaussianBlur(img,(5,5),.85),p(points(-24,220,-74,74))
    errors=[];total=0
    for tilt in [-22,0,22]:
        for yaw in [-35,0,35]:
            for roll in [0,30,90,180,270]:
                for z in [340,565]:
                    img,expected=gen(tilt,yaw,roll,z)
                    m,ret,q=pose(img,f)
                    total+=1
                    if ret!=2:print('miss',m,tilt,yaw,roll,z)
                    else:errors.append(np.linalg.norm(q[:8].reshape((4,2))-expected,axis=1).mean())
    print('Locks, total, mean/median/p95/max corner error in px',len(errors),total,np.mean(errors),np.percentile(errors,[50,95,100]))
    tr=api.create_track()
    img,_=gen(5,12,-10,380)
    one=img.copy();one[360:]=152
    none=img*0
    print('Acquire, lock, partial, expire, reacquire, lost: ',[pose(i,f,t,tr)[:2] for i,t in [(one,1),(img,1.1),(one,1.17),(one,1.6),(img,2),(none,2.16)]])
    api.free_track(tr)
