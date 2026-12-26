import sys, subprocess, re, json, time, pathlib, resource, unicodedata, os
import numpy as np
from rapidfuzz.distance import Levenshtein
from pathlib import Path
model=sys.argv[1]
refs=json.loads(Path('refs.json').read_text())
files=list(refs)+['news.pcm']
def clean(s):
    return ''.join(x for x in unicodedata.normalize('NFKC',s).lower() if x.isalnum())
def scoring(mode,rows,wall,cpu,rss,size):
    lens=[len(clean(t)) for t in refs.values()]
    errors=blank=dup=0
    ja=total=0
    lags=[]
    details={}
    for file in files:
        part=[r for r in rows if r[0]==file]
        raw=''.join(x[-1] for x in part)
        details[file]=raw
        if file not in refs: continue
        p=clean(raw)
        err=Levenshtein.distance(clean(refs[file]),p);errors+=err
        blank+=int(not p)
        dup+=int(any(clean(r[-1])==clean(s[-1]) and clean(r[-1]) for r,s in zip(part,part[1:])))
        ja+=int(any(r[4]=='ja' for r in part) and all(r[4]=='ja' for r in part))
        total+=1
        lags.extend(int(r[3]) for r in part)
        print('CASE',model,mode,file,err,len(clean(refs[file])),raw[:130],flush=True)
    stats=dict(model=model,mode=mode,n=total,characters=sum(lens),edits=errors,cer=round(errors/sum(lens),4),all_ja=ja if model!='vosk' else None,blank=blank,dup=dup,
               p50_ms=round(float(np.median(lags)),1) if lags else None,p95_ms=round(float(np.percentile(lags,95)),1) if lags else None,
               wall=round(wall,2),cpu_s=round(cpu,2),rss_mib=round(rss/1024,1),mib=round(size/1048576,1))
    print('RESULT',json.dumps(stats,ensure_ascii=False),flush=True)
    print('NEWS',model,mode,details['news.pcm'][:240],flush=True)
    Path('scores-'+model+'-'+mode+'.json').write_text(json.dumps(dict(stats=stats,outputs=details,rows=rows),ensure_ascii=False,indent=2))
if model=='vosk':
    from vosk import Model, KaldiRecognizer, SetLogLevel
    SetLogLevel(-1)
    t=time.monotonic(); c=time.process_time()
    path='vosk-model-small-ja-0.22'
    engine=Model(path)
    rows=[]
    for f in files:
        data=Path(f).read_bytes()
        rec=KaldiRecognizer(engine,16000)
        t0=time.monotonic()
        parts=[]
        for i in range(0,len(data),3200):
            if rec.AcceptWaveform(data[i:i+3200]):parts.append(json.loads(rec.Result())['text'])
        parts.append(json.loads(rec.FinalResult())['text'])
        rows.append([f,0,len(data)//32,int((time.monotonic()-t0)*1000),'ja',''.join(parts)])
    scoring('stream',rows,time.monotonic()-t,time.process_time()-c,resource.getrusage(0).ru_maxrss,sum(f.stat().st_size for f in Path(path).rglob('*') if f.is_file()))
else:
    for mode in (['fixed'] if model=='v04' else ['whole','vad'] if model in ('base','small') else ['whole']):
        t=time.monotonic()
        subprocess.run(['/usr/bin/time','-f','%U %S %M','-o','usage.txt','java','-Djava.library.path=native','-cp','native','com.videolingo.live.WhisperEngine','model.bin',mode,*files],stdout=open('rows.txt','w'),check=True)
        wall=time.monotonic()-t
        rows=[x.split('\t') for x in Path('rows.txt').read_text().splitlines() if x.startswith('ROW\t')]
        assert rows
        user,syscpu,rss=map(float,Path('usage.txt').read_text().split())
        scoring(mode,[r[1:] for r in rows],wall,user+syscpu,rss,os.stat('model.bin').st_size)
