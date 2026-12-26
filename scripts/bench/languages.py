"""Check the actual language route on short, held-out FLEURS test reads (CC BY 4.0)."""
import io,json,subprocess,pathlib,tarfile,numpy as np,requests,soundfile as sf
from pathlib import Path
cases={}
for code,name in [('ja','ja_jp'),('ko','ko_kr'),('zh','cmn_hans_cn'),('en','en_us')]:
    n=0
    with requests.get('https://huggingface.co/datasets/google/fleurs/resolve/main/data/'+name+'/audio/test.tar.gz',stream=True,timeout=180) as r:
        r.raise_for_status()
        with tarfile.open(fileobj=r.raw,mode='r|gz') as tar:
            for entry in tar:
                if not entry.isfile() or not entry.name.endswith('.wav'):continue
                if any(x in entry.name for x in ['10203675650837159328','10214476888438240131','10256418415643044307','10281646305484957883']):continue
                a,rate=sf.read(io.BytesIO(tar.extractfile(entry).read()))
                if rate!=16000 or a.ndim!=1 or not 4<len(a)/rate<6.6:continue
                filename=code+str(n)+'.pcm'
                cases[filename]=[code,entry.name]
                a*=0.78/max(np.max(abs(a)),0.01)
                Path(filename).write_bytes((a.clip(-1,1)*32767).astype('<i2').tobytes())
                n+=1
                if n==4:break
    assert n==4
out=subprocess.check_output(['java','-Djava.library.path=native','-cp','native','com.videolingo.live.WhisperEngine','base.bin','vad',*cases],text=True)
rows=[s.split('\t') for s in out.splitlines() if s.startswith('ROW\t')]
correct=0
for path,(code,filename) in cases.items():
    seq=[r[5] for r in rows if r[1]==path and r[6].strip()]
    ok=bool(seq) and all(i==code for i in seq)
    correct+=ok
    print('ROUTE',code,filename,seq,ok)
print('LANGUAGE_RESULT',correct,'/',len(cases))
