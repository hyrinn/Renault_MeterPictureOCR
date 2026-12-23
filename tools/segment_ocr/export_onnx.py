from common import *
import torch.nn as nn,onnxruntime as ort,time,onnx

OUT=os.path.join(WORK,'segment_parseq_tiny.onnx')
m,tok=make(ckpt=os.path.join(WORK,'parseq_final.pt')); m.eval(); print(tok._itos)
T=9; INF=-1e4
class W(nn.Module):      # 입력: RGB [1,3,32,128] (-1~1), 출력: 확률 [1,9,12] (0=EOS, 1..10=숫자, 11='.')
    def __init__(s):
        super().__init__(); s.m=m
        am=torch.triu(torch.ones(T,T),1); q=am.clone(); q[torch.triu(torch.ones(T,T,dtype=torch.bool),2)]=0
        s.register_buffer('am',am*INF); s.register_buffer('qm',q*INF)
    def forward(s,x):
        M=s.m; mem=M.encode(x); pq=M.pos_queries[:,:T]; bos=torch.full((1,1),tok.bos_id,dtype=torch.long); t=bos; L=[]
        for i in range(T):
            p=M.head(M.decode(t,mem,s.am[:i+1,:i+1],tgt_query=pq[:,i:i+1],tgt_query_mask=s.am[i:i+1,:i+1])); L.append(p); t=torch.cat([t,p.argmax(-1)],1)
        t=torch.cat([bos,torch.cat(L,1)[:,:-1].argmax(-1)],1)
        pad=((t==tok.eos_id).float().cumsum(-1)>0).float()*INF
        return M.head(M.decode(t,mem,s.am,pad,pq,s.qm)).softmax(-1)
w=W().eval(); x=torch.randn(1,3,32,128)
with torch.no_grad():
    torch.onnx.export(w,(x,),OUT,input_names=['image'],output_names=['probs'],opset_version=17,dynamo=False)
    s=ort.InferenceSession(OUT); d=max(np.abs(s.run(None,{'image':(z:=torch.randn(1,3,32,128)).numpy()})[0]-w(z).detach().numpy()).max() for _ in range(5)); print(os.path.getsize(OUT)/1e6,'MB maxdiff',d,'shape',s.get_outputs()[0].shape,sorted({n.op_type for n in onnx.load(OUT).graph.node})[:60])

# 원본 추론 코드와 비교 (검증셋 100장)
_,V=load('val'); V=to_t(V[:100]); ref=m(tok,V,8).softmax(-1).detach(); se=ort.InferenceSession(OUT)
def dec(p): 
    o=''
    for i in p.argmax(-1): 
        if i==0: break
        o+=' 0123456789.'[int(i)]
    return o
o=[dec(se.run(None,{'image':v[None].numpy()})[0][0]) for v in V]; print('원본 구현과 판독 일치',np.mean([a==dec(b.numpy()) for a,b in zip(o,ref)]))
