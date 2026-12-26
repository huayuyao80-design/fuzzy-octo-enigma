#!/usr/bin/env bash
set -euo pipefail
dir=app/src/main/cpp
git clone --quiet --depth 1 --branch v1.7.6 https://github.com/ggml-org/whisper.cpp.git "$dir/whisper.cpp"
test "$(git -C "$dir/whisper.cpp" rev-parse HEAD)" = a8d002cfd879315632a579e73f0148d06959de36
sed -i 's/PRIVATE whisper log/PRIVATE whisper/' "$dir/CMakeLists.txt"
cmake -S "$dir" -B native -DCMAKE_BUILD_TYPE=Release -DCMAKE_CXX_FLAGS="-I$JAVA_HOME/include -I$JAVA_HOME/include/linux"
cmake --build native --target videolingo_whisper -j 4
javac -encoding UTF-8 -d native app/src/main/java/com/videolingo/live/{SpeechFrames,Detected}.java scripts/bench/WhisperEngine.java
pip install imageio-ffmpeg==0.6.0
curl -fsSL --retry 3 --max-time 180 -A 'VideoLingo benchmark/1.0 (https://github.com/huayuyao80-design/fuzzy-octo-enigma)' 'https://upload.wikimedia.org/wikipedia/commons/4/49/Spoken_Wikinews_-_Japanese_001_170103_Hakone_Ekiden.webm' -o news.webm
"$(python -c 'import imageio_ffmpeg; print(imageio_ffmpeg.get_ffmpeg_exe())')" -loglevel error -i news.webm -vn -ac 1 -ar 16000 -f s16le news.pcm
curl -fsSL --retry 3 --max-time 300 https://huggingface.co/ggerganov/whisper.cpp/resolve/c521a4b02f422512d734391fdf08bb08c0862f68/ggml-base-q5_1.bin -o base.bin
echo '422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898  base.bin' | sha256sum -c -
