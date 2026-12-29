from pathlib import Path
import ctypes as ct,cv2 as c,numpy as np,sys
root=Path(__file__).resolve().parent
api=ct.CDLL(str(root/'native/Release/prism.dll'))
api.create_detector.restype=ct.c_void_p
api.find_pair.argtypes=[ct.c_void_p,ct.c_void_p,ct.c_int,ct.c_int,ct.c_int,ct.c_void_p]
api.free_detector.argtypes=[ct.c_void_p]
det=api.create_detector()
def find(img):
    y=c.cvtColor(img,c.COLOR_BGR2GRAY) if img.ndim==3 else img
    o=np.zeros((2,4,2),'f')
    k=api.find_pair(det,y.ctypes.data,y.shape[1],y.shape[0],y.strides[0],o.ctypes.data)
    return k,o
if __name__=='__main__':
    for i in range(2):
        print(find(c.imread(str(root/f'v2tests/tag-203.2-{i}.png'))))
    if len(sys.argv)>1:
        v=c.VideoCapture(sys.argv[1]);v.set(1,32)
        for i in range(32,80):
            ok,im=v.read();k,a=find(im)
            if k:print(i,k,a.astype(int).tolist() if k==3 else '')
    api.free_detector(det)
