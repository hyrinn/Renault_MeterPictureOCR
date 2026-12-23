"""PARSeq-tiny 7세그먼트 파인튜닝 공용 코드 (데이터, 전처리, 증강, 모델)."""
import sys,os,math,cv2,numpy as np,pandas as pd,torch,warnings
warnings.filterwarnings('ignore'); cv2.setNumThreads(1)
HERE=os.path.dirname(os.path.abspath(__file__)); WORK=os.environ.get('SEGMENT_OCR_WORK',os.path.join(HERE,'work'))
sys.path.insert(0,os.path.join(WORK,'parseq'))
from strhub.models.parseq.model import PARSeq
from strhub.data.utils import Tokenizer
CS94="0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"
CS11="0123456789."
D=os.path.join(WORK,'data')
def load(split):
    df=pd.read_csv(f'{D}/{split}/labels.csv',dtype=str)
    X=np.stack([cv2.resize(cv2.cvtColor(cv2.imread(f'{D}/{split}/images/{i}'),cv2.COLOR_BGR2RGB),(256,80),interpolation=cv2.INTER_AREA) for i in df['image']])
    return df,X
def to_t(X):  # (N,80,256,3) uint8 -> (N,3,32,128) [-1,1]
    Y=np.stack([cv2.resize(x,(128,32),interpolation=cv2.INTER_AREA) for x in X])
    return torch.from_numpy(Y).permute(0,3,1,2).float()/127.5-1
def make(cs=CS11,ckpt=None):
    tok94=Tokenizer(CS94); sd=torch.load(os.path.join(WORK,'parseq_tiny.pt'),weights_only=True,map_location='cpu')
    sd={k.removeprefix('model.'):v for k,v in sd.items()}
    tok=Tokenizer(cs)
    m=PARSeq(len(tok),25,[32,128],[4,8],192,3,4,12,6,4,1,True,1,0.1)
    if cs!=CS94:   # keep only the pretrained rows for digits, '.', EOS/BOS/PAD
        idx=[tok94._stoi[t] for t in tok._itos]
        sd['text_embed.embedding.weight']=sd['text_embed.embedding.weight'][idx]
        h=idx[:-2]; sd['head.weight']=sd['head.weight'][h]; sd['head.bias']=sd['head.bias'][h]
    m.load_state_dict(sd)
    if ckpt: m.load_state_dict(torch.load(ckpt,weights_only=True))
    return m,tok
@torch.inference_mode()
def predict(m,tok,X,bs=100,maxlen=None):
    m.eval(); out=[];conf=[]
    for i in range(0,len(X),bs):
        p=m(tok,to_t(X[i:i+bs]),maxlen).softmax(-1)
        l,c=tok.decode(p); out+=l; conf+=[float(q[:len(s)].min()) if len(s) else 0. for s,q in zip(l,c)]
    return out,conf
def aug(x,r):
    h,w=x.shape[:2]; bv=[int(v) for v in np.median(x[:, :6].reshape(-1,3),0)]
    s=r.uniform(.8,1.4); a=r.uniform(-4,4)
    M=cv2.getRotationMatrix2D((w/2,h/2),a,s); M[0,1]+=r.uniform(-.12,.12)
    M[0,2]+=r.uniform(-.06,.06)*w; M[1,2]+=r.uniform(-.08,.08)*h
    x=cv2.warpAffine(x,M,(w,h),borderValue=bv,flags=cv2.INTER_LINEAR)
    f=x.astype(np.float32)/255
    f=np.clip(f,0,1)**r.uniform(.6,1.6)
    f=(f-.5)*r.uniform(.5,1.2)+.5+r.uniform(-.15,.15)
    f*=1+r.uniform(-.12,.12,3)
    if r.random()<.4:   # smooth light gradient / glare
        yy,xx=np.mgrid[0:h,0:w].astype(np.float32); cx,cy=r.uniform(0,w),r.uniform(0,h)
        f+=(r.uniform(.1,.5)*np.exp(-((xx-cx)**2/(2*r.uniform(15,70)**2)+(yy-cy)**2/(2*r.uniform(8,35)**2))))[...,None]
    if r.random()<.5: f=cv2.GaussianBlur(f,(0,0),r.uniform(.3,1.8))
    if r.random()<.6: f=f+r.normal(0,r.uniform(.01,.08),f.shape)
    x=(np.clip(f,0,1)*255).astype(np.uint8)
    if r.random()<.4: x=cv2.imdecode(cv2.imencode('.jpg',x,[1,int(r.integers(25,80))])[1],1)
    return x
