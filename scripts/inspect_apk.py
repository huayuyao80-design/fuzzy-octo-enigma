import hashlib, zipfile, tempfile,sys,struct,pathlib,shutil,xml.etree.ElementTree as xml
def require_sha(stream,expected):
    assert hashlib.file_digest(stream,'sha256').hexdigest()==expected
def elf_alignment(so):
    assert so[:5]==b'\x7fELF\x02'
    phoff=struct.unpack_from('<Q',so,32)[0]
    stride,count=struct.unpack_from('<HH',so,54)
    return min(struct.unpack_from('<Q',so,i+48)[0] for i in range(phoff,phoff+stride*count,stride) if struct.unpack_from('<I',so,i)[0]==1)
def verify(path):
    with zipfile.ZipFile(path) as z:
        assert z.testzip() is None
        libs=[n for n in z.namelist() if n.endswith('.so') and n.startswith('lib/')]
        assert all(n.startswith('lib/arm64-v8a/') for n in libs)
        for name in ['libvideolingo_whisper.so','libonnxruntime.so','libonnxruntime4j_jni.so']:
            assert 'lib/arm64-v8a/'+name in libs
        for name in libs: print('ELF',name,elf_alignment(z.read(name)))
        prefix='assets/voice/'
        with z.open(prefix+'ggml-base-q5_1.bin') as f:require_sha(f,'422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898')
        expected={s.split()[1]:s.split()[0] for s in z.read(prefix+'models.sha256').decode().splitlines()}
        assert expected['encoder_model.onnx']=='53947d449e874d9bebbb4ab82c95f2617438af46a94f5c7bf17805a24ada7f5a'
        assert expected['decoder_model.onnx']=='209264b3d7b43e19ee479d13305f69a00732ac7effcd3ea75ba67425e2858c8b'
        with tempfile.TemporaryFile() as temp:
            with z.open(prefix+'ja-zh.zip') as src:shutil.copyfileobj(src,temp)
            temp.seek(0);require_sha(temp,expected.pop('ja-zh.zip'))
            with zipfile.ZipFile(temp) as mt:
                assert set(mt.namelist())==set(expected)
                for n,sha in expected.items():
                    with mt.open(n) as f:require_sha(f,sha)
    print('verified',path,pathlib.Path(path).stat().st_size)
if __name__=='__main__':
    verify(sys.argv[1])
    tests=[xml.parse(f).getroot() for f in pathlib.Path('app/build/test-results/testReleaseUnitTest').glob('TEST-*.xml')]
    if tests:
        n=sum(int(t.get('tests')) for t in tests)
        assert all(t.get('errors')=='0' and t.get('failures')=='0' and t.get('skipped')=='0' for t in tests)
        print('Unit test total',n)
