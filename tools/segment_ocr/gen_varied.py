"""숫자 모양과 간격을 다양하게 바꾼 7세그먼트 합성 이미지.
gen_synth.py 는 소수점이 있으면 간격도 넓혀서 모델이 간격을 소수점으로 배운다.
여기서는 소수점을 기존 간격 안에 그리고, 간격은 소수점과 무관하게 정한다. 시험용 DSEG 글꼴은 쓰지 않는다."""
import sys,os,random,argparse,numpy as np,cv2,pandas as pd
sys.path.insert(0,os.path.join(os.path.dirname(os.path.abspath(__file__)),'..','meter_dataset'))
from gen_synth import generate_gt,DIGIT_SEGMENTS
def seg(k,w,h,t,g,tp):  # 0 위,1 좌상,2 우상,3 중간,4 좌하,5 우하,6 아래
    m=h/2; c=t*tp
    H=lambda y0,y1:[(g,y0),(w-g,y0),(w-g-c,y1),(g+c,y1)]
    V=lambda x0,x1,a,b:[(x0,a+g),(x1,a+g+c),(x1,b-g-c),(x0,b-g)]
    return {0:H(0,t),6:H(h,h-t),3:[(g+t/2,m-t/2),(w-g-t/2,m-t/2),(w-g,m),(w-g-t/2,m+t/2),(g+t/2,m+t/2),(g,m)],
            1:V(0,t,0,m),4:V(0,t,m,h),2:V(w,w-t,0,m),5:V(w,w-t,m,h)}[k]
def render(gl,dp,r,W=768,H=240):
    lcd=r.random()<.5
    if lcd: bg=r.integers(90,215)+r.integers(-22,23,3); fg=bg*r.uniform(.08,.5)
    else: bg=r.integers(3,45,3).astype(float); fg=np.array([(255,60,40),(60,255,90),(255,170,40),(70,170,255),(240,240,240),(255,240,60)][r.integers(6)])*r.uniform(.55,1)
    n=len(gl); asp=r.uniform(1.5,2.4); sp=r.uniform(.1,.5); tw=W*r.uniform(.42,.68); w=tw/(n+(n-1)*sp); h=w*asp
    if h>150: w*=150/h; h=150
    step=w*(1+sp); t=w*r.uniform(.09,.24); g=w*r.uniform(0,.05); tp=r.uniform(0,1); sl=r.uniform(0,.2) if r.random()<.5 else 0
    # 간격 하나를 넓히는 일은 소수점 유무와 상관없이 일어난다
    wide=int(r.integers(0,n-1)) if r.random()<.2 else (dp if dp>=0 and r.random()<.2 else -1); ex=w*r.uniform(.1,.35)
    x0=(W-(n*w+(n-1)*w*sp+(ex if wide>=0 else 0)))/2+r.uniform(-15,15); y0=(H-h)/2+r.uniform(-10,10)
    img=np.empty((H,W,3),np.uint8); img[:]=np.clip(bg,0,255); gh=bg+(fg-bg)*r.uniform(.05,.2) if r.random()<.4 else None
    P=lambda pts,x:np.int32([[(x+px+(h-py)*sl)*16,(y0+py)*16] for px,py in pts]); col=lambda c:[int(v) for v in np.clip(c,0,255)]
    ds=w*r.uniform(.12,.26); gd=gh is not None and r.random()<.4; x=x0
    for i,c in enumerate(gl):
        for k in range(7):
            on=k in DIGIT_SEGMENTS[c]
            if on or gh is not None: cv2.fillPoly(img,[P(seg(k,w,h,t,g,tp),x)],col(fg if on else gh),cv2.LINE_AA,4)
        if i<n-1 and (i==dp or gd):
            cx=x+w+w*sp/2; cy=h-ds/2; cv2.circle(img,(int((cx+ds/2*sl)*16),int((y0+cy)*16)),int(min(ds,w*sp*1.1+w*.04)/2*16),col(fg if i==dp else gh),-1,cv2.LINE_AA,4)
        x+=step+(ex if i==wide else 0)
    if not lcd and r.random()<.7:
        f=img.astype(np.float32); s=cv2.resize(img,(W//4,H//4)); img=np.clip(f+cv2.resize(cv2.GaussianBlur(s,(0,0),r.uniform(.8,2.5)),(W,H)).astype(np.float32)*r.uniform(.2,.8),0,255).astype(np.uint8)
    if r.random()<.3: cv2.rectangle(img,(10,10),(W-10,H-10),col(bg*.7),3)
    return img
if __name__=='__main__':
    ap=argparse.ArgumentParser(); ap.add_argument('--count',type=int); ap.add_argument('--seed',type=int); ap.add_argument('--out'); a=ap.parse_args()
    rng=random.Random(a.seed); r=np.random.default_rng(a.seed); os.makedirs(a.out+'/images',exist_ok=True); R=[]
    for i in range(a.count):
        gl,dp,_,_=generate_gt(.35,rng); f=f'var_{i:05d}.png'; cv2.imwrite(f'{a.out}/images/{f}',render(gl,dp,r)[...,::-1])
        R.append((f,''.join(c+('.' if k==dp else '') for k,c in enumerate(gl)),'변형'))
    pd.DataFrame(R,columns=['image','gt','conditions']).to_csv(a.out+'/labels.csv',index=False)
