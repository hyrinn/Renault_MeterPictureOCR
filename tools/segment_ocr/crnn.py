from common import *
import torch.nn as nn,torch.nn.functional as F
class CRNN(nn.Module):   # Shi et al. 2015 구조, 32x128 입력 -> 33 타임스텝
    def __init__(s,nc=12):
        super().__init__(); c=lambda i,o,k=3,p=1,bn=False:[nn.Conv2d(i,o,k,1,p)]+([nn.BatchNorm2d(o)] if bn else [])+[nn.ReLU(True)]
        s.cnn=nn.Sequential(*c(3,64),nn.MaxPool2d(2),*c(64,128),nn.MaxPool2d(2),*c(128,256,bn=True),*c(256,256),nn.MaxPool2d((2,2),(2,1),(0,1)),*c(256,512,bn=True),*c(512,512),nn.MaxPool2d((2,2),(2,1),(0,1)),*c(512,512,2,0,bn=True))
        s.r1=nn.LSTM(512,256,bidirectional=True,batch_first=True); s.l1=nn.Linear(512,256); s.r2=nn.LSTM(256,256,bidirectional=True,batch_first=True); s.l2=nn.Linear(512,nc)
    def forward(s,x): x=s.cnn(x).squeeze(2).transpose(1,2); return s.l2(s.r2(s.l1(s.r1(x)[0]))[0])
def ctc_loss(m,im,lab):
    o=m(im).float().log_softmax(-1).transpose(0,1); y=torch.tensor([CS11.index(c)+1 for l in lab for c in l])
    return F.ctc_loss(o,y,torch.full((len(lab),),o.shape[0]),torch.tensor([len(l) for l in lab]),zero_infinity=True)
@torch.inference_mode()
def ctc_predict(m,X,bs=100):
    m.eval(); P=[];C=[]
    for i in range(0,len(X),bs):
        v,k=m(to_t(X[i:i+bs])).softmax(-1).max(-1)
        for a,b in zip(k.tolist(),v.tolist()):
            s='';c=1.;pr=0
            for q,u in zip(a,b):
                if q and q!=pr: s+=CS11[q-1]; c=min(c,u)
                pr=q
            P.append(s);C.append(c if s else 0.)
    return P,C
