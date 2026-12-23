# 학습 생성기와 독립적인 시험셋: DSEG7 폰트 + 촬영 왜곡. 학습·모델 선택에는 쓰지 않는다.
import sys,os,random,glob,numpy as np,cv2,pandas as pd
from PIL import Image,ImageDraw,ImageFont
from common import WORK,HERE
sys.path.insert(0,os.path.join(HERE,'..','meter_dataset')); from gen_synth import generate_gt
SEED=int(sys.argv[1]); NAME=sys.argv[2]
rng=random.Random(SEED); r=np.random.default_rng(SEED); out=os.path.join(WORK,'data',NAME); os.makedirs(out+'/images',exist_ok=True)
fonts=sorted(f for k in('Classic','Modern') for f in glob.glob(os.path.join(WORK,'dseg','package','fonts',f'DSEG7-{k}','*.ttf')))
uf=os.environ.get('UNIT_FONT') or '/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'; rows=[]
for n in range(600):
    W,H=768,240; g,dp,lz,rep=generate_gt(.2,rng); s=''.join(c+('.' if i==dp else '') for i,c in enumerate(g)); C=[]
    lcd=r.random()<.5
    if lcd: bg=np.array([r.integers(110,200)]*3)+r.integers(-20,21,3); fg=(bg*r.uniform(.1,.45)).astype(int)
    else:
        bg=r.integers(3,40,3); fg=np.array([(255,60,40),(60,255,90),(255,170,40),(70,170,255),(240,240,240)][r.integers(5)])
    C.append('LCD' if lcd else 'LED')
    f=fonts[r.integers(len(fonts))]; size=60
    unit=r.random()<.35; tw=W*r.uniform(.5,.72 if unit else .88)
    size=int(60*tw/ImageFont.truetype(f,60).getlength(s)); size=min(size,190); F=ImageFont.truetype(f,size)
    tw=F.getlength(s); x0=(W-tw)/2-(60 if unit else 0)+r.uniform(-15,15); y0=(H-size)/2+r.uniform(-12,12)
    im=Image.new('RGB',(W,H),tuple(int(v) for v in np.clip(bg,0,255))); d=ImageDraw.Draw(im)
    if r.random()<.4:
        gh=bg+(fg-bg)*r.uniform(.06,.2); d.text((x0,y0),''.join('8' if c!='.' else c for c in s),font=F,fill=tuple(int(v) for v in gh)); C.append('잔상')
    d.text((x0,y0),s,font=F,fill=tuple(int(v) for v in np.clip(fg,0,255)))
    if unit:
        d.text((min(x0+tw+14,W-95),y0+size*.55),['kWh','m³','Nm³','ton','MWh'][r.integers(5)],font=ImageFont.truetype(uf,34),fill=tuple(int(v) for v in np.clip(fg,0,255))); C.append('단위표시')
    a=np.asarray(im).astype(np.float32)/255
    if not lcd: a=np.clip(a+cv2.GaussianBlur(a,(0,0),r.uniform(3,10))*r.uniform(.2,.9),0,1)
    if r.random()<.35:
        q=np.float32([[0,0],[W,0],[W,H],[0,H]]); p=q+np.float32(r.uniform(-1,1,(4,2)))*np.float32([35,20]); R=cv2.getRotationMatrix2D((W/2,H/2),r.uniform(-5,5),1)
        p=cv2.transform(p[None],R)[0]; a=cv2.warpPerspective(a,cv2.getPerspectiveTransform(q,np.float32(p)),(W,H),borderMode=cv2.BORDER_REPLICATE); C.append('기울임')
    if r.random()<.3:
        yy,xx=np.mgrid[0:H,0:W].astype(np.float32); g2=np.exp(-((xx-r.uniform(150,620))**2/(2*r.uniform(30,110)**2)+(yy-r.uniform(60,180))**2/(2*r.uniform(15,50)**2)))
        a=a+(r.uniform(.3,.8)*g2)[...,None]; C.append('빛번짐')
    if r.random()<.25: a=a*r.uniform(.3,.6); C.append('어두움')
    if r.random()<.25: a=cv2.GaussianBlur(a,(0,0),r.uniform(2,5)); C.append('흐림')
    if r.random()<.2:
        k=int(r.integers(7,20)); K=np.zeros((k,k),np.float32); cv2.line(K,(0,int(r.integers(k))),(k-1,int(r.integers(k))),1,1); a=cv2.filter2D(a,-1,K/K.sum()); C.append('흔들림')
    if not set(C)&{'기울임','빛번짐','어두움','흐림','흔들림'}: C.append('정상')
    if '.' in s: C.append('소수점')
    a=a+r.normal(0,r.uniform(.005,.04),a.shape); x=(np.clip(a,0,1)*255).astype(np.uint8)
    x=cv2.imdecode(cv2.imencode('.jpg',x[...,::-1],[1,int(r.integers(40,90))])[1],1); nm=f'shift_{n:04d}.png'; cv2.imwrite(f'{out}/images/{nm}',x); rows.append((nm,s,';'.join(C)))
pd.DataFrame(rows,columns=['image','gt','conditions']).to_csv(out+'/labels.csv',index=False)
ims=[cv2.resize(cv2.imread(f'{out}/images/{rows[i][0]}'),(240,75)) for i in range(24)]
cv2.imwrite(os.path.join(WORK,NAME+'_preview.png'),np.vstack([np.hstack(ims[i:i+4]) for i in range(0,24,4)]))
