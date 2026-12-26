"""FLEURS Japanese test read speech (Google, CC-BY-4.0), plus deterministic perturbations."""
import pathlib, subprocess, json, tarfile, numpy as np, soundfile as sf, imageio_ffmpeg, io
from pathlib import Path
def get(f, dest):
    subprocess.run(['curl','-fLsS','--retry','3','--max-time','330','https://huggingface.co/datasets/google/fleurs/resolve/main/data/ja_jp/'+f,'-o',dest],check=True)
get('test.tsv','ja.tsv')
get('audio/test.tar.gz','ja.tar.gz')
rows={}
for row in Path('ja.tsv').read_text().splitlines():
    cells=row.split('\t')
    if len(cells)>6:rows[cells[1]]=(cells[2],cells[-1])
data=[]
with tarfile.open('ja.tar.gz','r|gz') as t:
    for item in t:
        k=Path(item.name).name
        if k not in rows or not item.isfile(): continue
        a,sr=sf.read(io.BytesIO(t.extractfile(item).read()))
        if not (sr==16000 and a.ndim==1 and 4.5<len(a)/sr<10.0):continue
        ref,gender=rows[k]
        if ref in [r[1] for r in data]:continue
        if len(data)==1 and gender==data[0][-1] and gender.lower() in ("male","female"):continue
        a=a*0.78/max(0.01,np.max(abs(a)))
        data.append((a,ref,k,gender))
        if len(data)>=4:break
assert len(data)>=2
refs={}
def add(name,a,ref):
    Path(name+'.pcm').write_bytes((a.clip(-1,1)*32767).astype('<i2').tobytes())
    refs[name+'.pcm']=ref
for n,(a,ref,k,gender) in enumerate(data):
    print('SOURCE',n,k,gender,len(a)/16000,ref)
    add('read'+str(n),a,ref)
a,ref,*_=data[0]
s=np.random.default_rng(7).normal(0,np.sqrt(np.mean(a*a))*10**(-10/20),len(a))
add('noise10',a+s,ref)
fast=subprocess.check_output([imageio_ffmpeg.get_ffmpeg_exe(),'-loglevel','error','-f','s16le','-ar','16000','-ac','1','-i','read0.pcm','-af','atempo=1.35','-f','s16le','-'])
add('fast135',np.frombuffer(fast,dtype='<i2')/32768.,ref)
add('two',np.concatenate([a,np.zeros(10400),data[1][0]]),ref+data[1][1])
try:
    import pyopenjtalk
    line='おはようございます。今日はどこに行きますか。駅まで一緒に行きましょう。'
    signal,rate=pyopenjtalk.tts(line)
    add('daily',np.interp(np.arange(0,len(signal),rate/16000),np.arange(len(signal)),signal)/32768,line)
except Exception as e: print('NO DAILY',str(e)[:200])
Path('refs.json').write_text(json.dumps(refs,ensure_ascii=False))
