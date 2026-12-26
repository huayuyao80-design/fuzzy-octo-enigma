"""Transport only a PUBLIC APK signing block. Exact candidate and result digests are mandatory."""
import base64, hashlib, json, pathlib, struct, sys, zipfile
def sha(b):return hashlib.sha256(b).hexdigest()
def offset(b):
    pos=b.rindex(b'PK\x05\x06',-65557)
    if pos+22+struct.unpack_from('<H',b,pos+20)[0]!=len(b):raise ValueError("Invalid EOCD")
    return pos,struct.unpack_from('<I',b,pos+16)[0]
def compose(data,record):
    if sha(data)!=record['unsigned']:raise ValueError("Unsigned candidate does not match")
    e,d=offset(data)
    block=base64.b64decode(record['block'], validate=True)
    if len(block)>65536 or not block.endswith(b'APK Sig Block 42'):raise ValueError("Signing block missing")
    pad=record['padding']
    if not 0<=pad<65536:raise ValueError("Invalid alignment")
    return data[:d]+bytes(pad)+block+data[d:e+16]+struct.pack('<I',d+pad+len(block))+data[e+20:]
if __name__=='__main__':
    action,source,target,manifest=sys.argv[1:]
    data=pathlib.Path(source).read_bytes()
    path=pathlib.Path(target)
    metadata=pathlib.Path(manifest)
    if action=='diff':
        result=path.read_bytes()
        _,d=offset(data);_,new=offset(result)
        length=struct.unpack_from('<Q',result,new-24)[0]+8
        entry={'unsigned':sha(data),'signed':sha(result),'padding':new-length-d,'block':base64.b64encode(result[new-length:new]).decode()}
        if compose(data,entry)!=result:raise ValueError("Extra changes outside signing block")
        metadata.write_text(json.dumps(entry,indent=2)+'\n')
    elif action=='apply':
        entry=json.loads(metadata.read_text())
        result=compose(data,entry)
        if sha(result)!=entry['signed']:raise ValueError("Signed digest does not match")
        path.write_bytes(result)
    else:raise ValueError(action)
    print(target,sha(result),len(result))
