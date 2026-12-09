import hashlib
import pathlib
import sys
import zipfile

folder = pathlib.Path(sys.argv[1])
ids = ["vosk-model-small-en-us-0.15","vosk-model-small-ja-0.22","vosk-model-small-ko-0.22"]
for model in ids:
    p = folder / (model + ".zip")
    with zipfile.ZipFile(p) as z:
        entries = z.infolist()
        assert len(entries) <= 4096, model
        assert sum(e.file_size for e in entries) <= 512 * 1024 * 1024, model
        names = set()
        for e in entries:
            n = e.filename.rstrip("/")
            assert n == model or n.startswith(model + "/"), (model,n)
            rel = n[len(model):].lstrip("/")
            assert "\\" not in rel and all(k not in (".","..") and ":" not in k for k in rel.split("/")), n
            assert n not in names, n
            names.add(n)
        def exists(n):
            key = model + "/" + n
            return key in names and z.getinfo(key).file_size > 0
        assert all(exists(n) for n in ("am/final.mdl","conf/model.conf","conf/mfcc.conf")), model
        assert exists("graph/HCLG.fst") or (exists("graph/HCLr.fst") and exists("graph/Gr.fst")), model
        assert z.testzip() is None, model
    digest = hashlib.file_digest(p.open("rb"),"sha256").hexdigest()
    print(f"{model}: archive validation passed, {p.stat().st_size} bytes, sha256={digest}")
    if len(sys.argv)>2:
        with zipfile.ZipFile(sys.argv[2]) as apk:
            with apk.open("assets/voice/"+p.name) as asset:
                assert hashlib.file_digest(asset,"sha256").hexdigest() == digest, model
        print(f"{model}: APK asset matches downloaded archive")
