"""Both proportionally scaled 36h11 fiducials on one 40 x 30 mm label."""
from pathlib import Path
import sys,subprocess
base=Path(__file__).resolve().parent
sys.path.insert(0,str(base/'deps'))
import numpy as np,cv2
from reportlab.pdfgen import canvas
from reportlab.lib.units import mm
from pypdf import PdfReader
from PIL import Image
out=base.parent/'outputs'
out.mkdir(exist_ok=True)
test=base/'v2tests'
test.mkdir(exist_ok=True)
pdf=out/'Prism-Card-Labels-40x30.pdf'
d=cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_APRILTAG_36h11)
doc=canvas.Canvas(str(pdf),pagesize=(40*mm,30*mm),pageCompression=1)
doc.setTitle('PRISM 80 / 40 x 30 mm / LEFT 02 TOP - RIGHT 03 BOTTOM')
doc.scale(mm,mm)
size=30*80/138
u=size/10
centres=[10.7,29.3]
for i,(n,cap) in enumerate(((2,'TOP'),(3,'BASE'))):
    x=centres[i]
    tag=np.rot90(cv2.aruco.generateImageMarker(d,n,8),-1)
    doc.setFillColorRGB(0,0,0)
    for j,row in enumerate(tag):
        for l,r in np.diff(np.r_[False,row==0,False].astype('int8')).nonzero()[0].reshape((-1,2)):
            doc.rect(x+u*(int(l)-4),15+u*(3-j),u*int(r-l),u,stroke=0,fill=1)
    doc.saveState();doc.setLineWidth(.115)
    doc.setDash([.62,.6]);doc.rect(x-size/2,15-size/2,size,size,stroke=1,fill=0);doc.restoreState()
    doc.setFont('Helvetica-Bold',2.65)
    doc.drawCentredString(x-1.1,25.28,'0'+str(n))
    doc.setLineWidth(.32)
    doc.line(x+1.92,25.28,x+1.92,27.65);doc.line(x+1.12,26.79,x+1.92,27.65);doc.line(x+2.72,26.79,x+1.92,27.65)
    doc.setFont('Helvetica-Bold',2.22);doc.drawCentredString(x,2.52,cap)
doc.showPage();doc.save()
rd=PdfReader(str(pdf))
assert len(rd.pages)==1 and np.allclose([float(rd.pages[0].mediabox.width)/mm,float(rd.pages[0].mediabox.height)/mm],[40,30],atol=1e-4)
for dpi in [203.2,300,609.6]:
    prefix=test/('cardlbl'+str(dpi));k=dpi/25.4
    subprocess.run(['pdftoppm','-singlefile','-r',str(dpi),'-png',str(pdf),str(prefix)],check=True)
    im=Image.open(str(prefix)+'.png').convert('L')
    im=im.crop((0,0,round(40*k),round(30*k))).point(lambda v:255 if v>=128 else 0,mode='1')
    if dpi==609.6:im.save(out/'Prism-Card-Labels-40x30.png',dpi=(dpi,dpi))
    for i,x in enumerate(centres):
        sq=im.crop(tuple(round(v*k) for v in (x-size/2,15-size/2,x+size/2,15+size/2)))
        sq.save(test/f'tag-{dpi}-{i}.png')
        gray=np.array(sq.convert('L'))
        block=cv2.copyMakeBorder(gray,13,13,13,13,cv2.BORDER_CONSTANT,value=25)
        corners,ids,_=cv2.aruco.ArucoDetector(d).detectMarkers(block)
        print(dpi,i,gray.shape,ids,corners[0].squeeze().tolist())
        assert ids is not None and ids[0,0]==i+2
