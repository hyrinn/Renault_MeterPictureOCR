from common import *
import time,argparse,torch.nn as nn,torch.nn.functional as F
ap=argparse.ArgumentParser(); ap.add_argument('--model'); ap.add_argument('--aug',type=int); ap.add_argument('--ep',type=int,default=4); ap.add_argument('--lr',type=float,default=3e-4); ap.add_argument('--name'); ap.add_argument('--bf',type=int,default=0); ap.add_argument('--limit',type=int,default=0); ap.add_argument('--seed',type=int,default=0); ap.add_argument('--threads',type=int,default=2); ap.add_argument('--train',default='train'); ap.add_argument('--val',default='val'); ap.add_argument('--init')
A=ap.parse_args(); torch.set_num_threads(A.threads); torch.manual_seed(A.seed); r=np.random.default_rng(A.seed)
sets=lambda q:(lambda L:(pd.concat([a for a,_ in L]),np.concatenate([b for _,b in L])))([load(z) for z in q.split(',')])
df,X=sets(A.train); vdf,VX=sets(A.val); G=list(df['gt']); VG=list(vdf['gt'])
UN=['kWh','m3','Nm3','ton','MWh','V','A']
def unit(x):   # 생성기에서 비어 있는 단위 라벨을 숫자 오른쪽에 그려 넣음 (시험셋과 다른 글꼴)
    g=np.abs(np.diff(x[25:55].astype(np.int16).sum(-1),axis=1)).max(0)[:225]; e=np.where(g>max(40,g.max()*.4))[0]
    if len(e)==0: return x
    x=x.copy(); cx=int(e[-1])+int(r.integers(4,12)); med=np.median(x[25:55,20:235].reshape(-1,3),0)
    col=[int(v) for v in ((med*.3) if med.mean()>90 else np.clip(med+r.integers(120,220),0,255))]
    cv2.putText(x,UN[r.integers(len(UN))],(cx,int(r.integers(42,56))),int(r.choice([0,2,3])),float(r.uniform(.3,.5)),col,1,cv2.LINE_AA); return x
def batch(ix):
    if not A.aug: return to_t(X[ix])
    return to_t(np.stack([aug(unit(X[i]) if r.random()<.35 else X[i],r) for i in ix]))
if A.model=='parseq':
    m,tok=make(CS11,os.path.join(WORK,A.init) if A.init else None)
    def loss_fn(im,lab):   # 공식 system.py 의 permutation LM 학습을 그대로 따름 (K=6: 정/역 + 무작위 2쌍)
        tgt=tok.encode(lab); mem=m.encode(im); n=tgt.shape[1]-2
        ps=torch.stack([torch.arange(n)]+[torch.randperm(n) for _ in range(2)]); ps=torch.stack([ps,ps.flip(-1)]).transpose(0,1).reshape(-1,n)
        ps=torch.cat([ps.new_zeros(len(ps),1),ps+1,ps.new_full((len(ps),1),n+1)],1); ps[1,1:]=n+1-torch.arange(n+1)
        ti,to=tgt[:,:-1],tgt[:,1:]; pad=(ti==tok.pad_id)|(ti==tok.eos_id); L=0;N=0
        for i,p in enumerate(ps):
            sz=len(p); k=torch.zeros(sz,sz,dtype=torch.bool)
            for j in range(sz): k[p[j],p[j+1:]]=True
            cm=k[:-1,:-1].clone(); k[torch.eye(sz,dtype=torch.bool)]=True; qm=k[1:,:-1]
            o=m.head(m.decode(ti,mem,cm,pad,tgt_query_mask=qm)).flatten(end_dim=1).float(); c=(to!=tok.pad_id).sum().item()
            L=L+c*F.cross_entropy(o,to.flatten(),ignore_index=tok.pad_id); N+=c
            if i==1: to=torch.where(to==tok.eos_id,tok.pad_id,to)
        return L/N
    ev=lambda Z: predict(m,tok,Z,maxlen=9)[0]
else:
    from crnn import CRNN,ctc_loss,ctc_predict
    m=CRNN(); loss_fn=lambda im,lab: ctc_loss(m,im,lab); ev=lambda Z: ctc_predict(m,Z)[0]
BS=64; ids=np.arange(len(X)); steps=len(X)//BS*A.ep
opt=torch.optim.AdamW(m.parameters(),A.lr,weight_decay=.01); sch=torch.optim.lr_scheduler.OneCycleLR(opt,A.lr,steps,pct_start=.1)
best=-1;t=time.time();st=0
for ep in range(A.ep):
    r.shuffle(ids); m.train(); tl=0
    for b in range(len(X)//BS):
        ix=ids[b*BS:(b+1)*BS]
        with torch.autocast('cpu',torch.bfloat16,enabled=bool(A.bf)): l=loss_fn(batch(ix),[G[i] for i in ix])
        opt.zero_grad(); l.backward(); nn.utils.clip_grad_norm_(m.parameters(),20.); opt.step(); sch.step(); tl+=l.item(); st+=1
        if A.limit and st>=A.limit: print('img/s',st*BS/(time.time()-t),l.item()); sys.exit()
    p=ev(VX); acc=np.mean([a==g for a,g in zip(p,VG)]); print(f'{A.name} ep{ep+1} loss {tl/(b+1):.4f} val_exact {acc:.4f} {time.time()-t:.0f}s',flush=True)
    if acc>=best: best=acc; torch.save(m.state_dict(),os.path.join(WORK,f'{A.name}.pt'))
