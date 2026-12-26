import sentencepiece as sp, json,subprocess
from pathlib import Path
lines=['おはようございます。','今日はどこに行きますか。','駅まで一緒に行きましょう。','この電車は東京駅に止まりますか。','群島や湖では、必ずしもヨットは必要ありません。','明日の会議は午後三時からです。','青山学院大学が箱根駅伝で総合三連覇を達成しました。','すみません、もう一度お願いします。']
tok=sp.SentencePieceProcessor(model_file='mt-work/source.spm')
ids=json.loads(Path('mt-work/vocab.json').read_text())
r=subprocess.run(['java','-cp','native:ort.jar','com.videolingo.live.MtBench',*lines],text=True,stdout=subprocess.PIPE,check=True)
print(r.stdout)
rows=[s for s in r.stdout.splitlines() if s.startswith('JA_ZH ')]
assert len(rows)==len(lines)
for line,out in zip(lines,rows):
    expected=[ids.get(piece,ids['<unk>']) for piece in tok.encode(line,out_type=str)]+[0]
    assert out.endswith(str(expected)),(line,expected,out)
