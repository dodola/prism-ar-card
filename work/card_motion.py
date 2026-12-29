from card_verify_pose import *
import math
w,h=1280,720
cam=np.array([[974,0,w/2],[0,974,h/2],[0,0,1.]])
card=np.full((1104,544),24,np.uint8)
for k in range(2):
    card[16+832*k:256+832*k,288:528]=c.resize(c.imread(str(root/f'v2tests/tag-203.2-{k}.png'),0),(240,240),interpolation=c.INTER_LINEAR)
def corners(x0,x1,y0,y1):return np.array([[x0,y0,0],[x1,y0,0],[x1,y1,0],[x0,y1,0]],'f')
tr=api.create_track()
errors=[];lost=0;num=210;prev=None
rng=np.random.default_rng(5)
for n in range(num):
 t=n/30
 a=np.array([.32*np.sin(t*1.7),.49*np.cos(t*1.25),.26*np.cos(t*2.9)])
 b=np.array([-78+22*np.cos(t*1.4),22*np.sin(t*1.24),413+84*np.cos(2*t)])
 def proj(points):return c.projectPoints(points,a,b,cam,None)[0].reshape(-1,2)
 H=c.getPerspectiveTransform(corners(0,544,0,1104)[:,:2].copy(),proj(corners(-51,17,-69,69)))
 ref=proj(corners(-24,220,-74,74))
 gray=c.warpPerspective(card,H,(w,h),borderValue=113)
 gray=c.GaussianBlur(gray,(5,5),.86)
 if prev is not None:
    mixed=c.addWeighted(gray,.9,prev,.1,0)
 else:mixed=gray
 prev=gray
 g=c.convertScaleAbs(mixed.astype('float32')*(.8+.19*np.cos(t*2.7))+rng.normal(6,3,(h,w)).astype('float32'))
 mask,state,q=pose(g,974,t+1,tr)
 if state==2:errors.append(np.linalg.norm(q[:8].reshape((4,2))-ref,axis=1))
 else:lost+=1
api.free_track(tr)
print('locked',len(errors),'missed',lost,'mean projected error, p95 and max',np.mean(errors),np.percentile(errors,[95,100]))
print('swapped and upside down')
for img in [np.vstack([card[552:],card[:552]]),np.vstack([np.rot90(card[:552],2),card[552:]])]:
 desk=np.full((1280,800),160,np.uint8);desk[70:1174,120:664]=img
 print(pose(desk,1200)[:2])
