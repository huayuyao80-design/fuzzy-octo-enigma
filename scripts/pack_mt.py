"""Build deterministic CPU JA -> ZH model archive. Never load pickle or model repository code."""
import pathlib, hashlib, json, struct, subprocess, zipfile, sys
from sentencepiece import sentencepiece_model_pb2 as model
out=pathlib.Path('app/src/main/assets/voice')
out.mkdir(exist_ok=True,parents=True)
tmp=pathlib.Path('mt-work')
tmp.mkdir(exist_ok=True)
upstream='https://huggingface.co/shun89/opus-mt-ja-zh/resolve/0728b51b9be02330f7bce262a4d47f611fd3a2a4/'
converted='https://huggingface.co/itorr/nowsub-models/resolve/b40d74821d4b7fc4ba4cc7a3ec0e8b0f08c6c1c8/'
def fetch(url,name,sha):
    p=tmp/name.split('/')[-1]
    if not p.exists() or hashlib.sha256(p.read_bytes()).hexdigest()!=sha:
        subprocess.run(['curl','-fsSL','--retry','3','--max-time','300',url+name,'-o',str(p)],check=True)
    assert hashlib.sha256(p.read_bytes()).hexdigest()==sha, name
    return p
fetch(converted,'ja-zh/encoder_model.onnx','53947d449e874d9bebbb4ab82c95f2617438af46a94f5c7bf17805a24ada7f5a')
fetch(converted,'ja-zh/decoder_model.onnx','209264b3d7b43e19ee479d13305f69a00732ac7effcd3ea75ba67425e2858c8b')
fetch(converted,'LICENSE.txt','cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30')
fetch(converted,'NOTICE.txt','d417dc6b7a5cfcf32d0948dace1bb379b7814a755cce936b4d9669c9f33cc6e8')
sp=model.ModelProto.FromString(fetch(upstream,'source.spm','25103859c8bbbe317e69b07551c55c53dc7943eebf078c56fbf5bc7f96d63289').read_bytes())
vocab=json.loads(fetch(upstream,'vocab.json','c85719669d5888c2ff300bf97c33168bc2e9e1821bbf1fa52f912eea07e69e58').read_text())
print('SPM',sp.trainer_spec.model_type,sp.normalizer_spec.name,len(sp.pieces),len(vocab),vocab.get('<unk>'),vocab.get('<pad>'))
assert sp.trainer_spec.model_type in (1,2)
with (tmp/'tokens.bin').open('wb') as f:
    def write(s):
        b=s.encode()
        f.write(struct.pack('>H',len(b))+b)
    f.write(struct.pack('>iii',sp.trainer_spec.model_type,vocab['<unk>'],len(vocab)))
    for piece,id in sorted(vocab.items(),key=lambda x:x[1]):
        f.write(struct.pack('>i',id))
        write(piece)
    pieces=[p for p in sp.pieces if p.type==1]
    f.write(struct.pack('>i',len(pieces)))
    for p in pieces:
        write(p.piece)
        f.write(struct.pack('>f',p.score))
names=['encoder_model.onnx','decoder_model.onnx','tokens.bin','LICENSE.txt','NOTICE.txt']
(tmp/'NOTICE.txt').write_text((tmp/'NOTICE.txt').read_text()+'\nVideoLingo adapted the original SentencePiece tables and vocabulary to tokens.bin.\n')
with zipfile.ZipFile(out/'ja-zh.zip','w',compression=zipfile.ZIP_STORED) as z:
    for name in names:z.writestr(zipfile.ZipInfo(name), (tmp/name).read_bytes())
with (out/'models.sha256').open('w') as f:
    for p in [out/'ja-zh.zip']+[tmp/n for n in names]:
        print(hashlib.sha256(p.read_bytes()).hexdigest(),p.name,file=f)
print((out/'models.sha256').read_text())
