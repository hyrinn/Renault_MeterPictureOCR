"""ONNX 모델로 시험셋을 읽어 tools/ocr_eval/meter_ocr_eval.py 용 CSV를 만든다.
사용: python evaluate.py <모델.onnx> <이미지폴더> <정답.csv> <출력.csv>   (이미지는 가이드 영역으로 자른 사진)"""
import sys,cv2,numpy as np,pandas as pd,onnxruntime as ort
model,images,gt,out=sys.argv[1:]; s=ort.InferenceSession(model); df=pd.read_csv(gt,dtype=str); rows=[]
for name in df['image']:
    im=cv2.imread(f'{images}/{name}')
    if im is None: sys.exit(f'이미지를 읽을 수 없습니다: {name}')
    x=(cv2.resize(cv2.cvtColor(im,cv2.COLOR_BGR2RGB),(128,32),interpolation=cv2.INTER_AREA).astype('f4')/127.5-1).transpose(2,0,1)[None]
    text='';conf=[]
    for v in s.run(None,{'image':x})[0][0]:
        k=int(v.argmax())
        if k==0: break
        text+=' 0123456789.'[k]; conf.append(float(v[k]))
    c=min(conf) if conf else 0.; ok=sum(q.isdigit() for q in text)==7 and text.count('.')<=1 and text[:1]!='.' and text[-1:]!='.' and c>=.8
    rows.append((name,text if ok else '',text,round(c,4)))
r=pd.DataFrame(rows,columns=['image','pred','raw','confidence']); r.to_csv(out,index=False)
g=df['gt'].str.strip(); print(f"완전일치 {(r['raw']==g).mean()*100:.2f}% | 자동확정 {(r['pred']!='').sum()}/{len(r)} | 자동확정 오답 {((r['pred']!='')&(r['pred']!=g)).sum()}")
