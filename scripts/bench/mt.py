"""Inspect CPU translation assets and signatures. Only public model metadata and weights."""
import requests, pathlib, hashlib, onnxruntime as ort, json
for repo in ['itorr/nowsub-models','shun89/opus-mt-ja-zh','ruozhi521/shiyin-mt-ja-zh-onnx']:
    r=requests.get('https://huggingface.co/api/models/'+repo,timeout=45)
    print(repo,r.status_code)
    if not r.ok: continue
    rev=r.json()['sha']
    names=[i['rfilename'] for i in r.json()['siblings']]
    print(rev,names[:40])
    for name in names:
        if repo.startswith('ruozhi') or not (name in ['NOTICE.txt','config.json','source.spm','vocab.json','SHA256SUMS.txt','LICENSE.txt'] or (name.startswith('ja-zh/') and name.endswith('.onnx'))):continue
        r=requests.get('https://huggingface.co/'+repo+'/resolve/'+rev+'/'+name,timeout=180)
        print(name,r.status_code,len(r.content),hashlib.sha256(r.content).hexdigest())
        if not r.ok: continue
        if name.endswith('.onnx'):
            s=ort.InferenceSession(r.content,providers=['CPUExecutionProvider'])
            print('inputs',[(i.name,i.shape,i.type)for i in s.get_inputs()][:6],'outputs',[(i.name,i.shape)for i in s.get_outputs()][:3])
        elif name in ('NOTICE.txt','config.json','SHA256SUMS.txt'):print(r.text[:1700])
