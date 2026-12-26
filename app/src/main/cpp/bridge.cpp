#include <jni.h>
#include <whisper.h>
#include <vector>
#include <string>
#include <cstdint>
extern "C" JNIEXPORT jlong JNICALL
Java_com_videolingo_live_WhisperEngine_nativeOpen(JNIEnv* e,jobject,jstring path){
    const char* p=e->GetStringUTFChars(path,nullptr);
    if(!p)return 0;
    auto params=whisper_context_default_params();params.use_gpu=false;
    auto* ctx=whisper_init_from_file_with_params(p,params);
    e->ReleaseStringUTFChars(path,p);
    return reinterpret_cast<jlong>(ctx);
}
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_videolingo_live_WhisperEngine_nativeRecognize(JNIEnv* e,jobject,jlong h,jshortArray pcm,jstring language){
    auto* ctx=reinterpret_cast<whisper_context*>(h);
    if(!ctx||!pcm||!language)return nullptr;
    const auto n=e->GetArrayLength(pcm);if(n<=0||n>480000)return nullptr;
    std::vector<jshort> raw(n);e->GetShortArrayRegion(pcm,0,n,raw.data());
    if(e->ExceptionCheck())return nullptr;
    std::vector<float> samples(n);for(int i=0;i<n;i++)samples[i]=raw[i]/32768.0f;
    const char* lang=e->GetStringUTFChars(language,nullptr);if(!lang)return nullptr;
    auto p=whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    p.n_threads=4;p.language=lang;p.translate=false;p.no_context=true;
    p.greedy.best_of=1; p.temperature_inc=0.0f; p.suppress_nst=true;
    // Japanese lock bypasses auto detection. Limit context only for <= 6.8 s clips.
    if (std::string(lang)=="ja" && n<=108800) p.audio_ctx=480;
    p.print_progress=false;p.print_realtime=false;p.print_timestamps=false;p.print_special=false;
    const int rc=whisper_full(ctx,p,samples.data(),n);
    e->ReleaseStringUTFChars(language,lang);
    if(rc!=0)return nullptr;
    const char* detected=whisper_lang_str(whisper_full_lang_id(ctx));
    std::string out=detected?detected:"und";out+="\n";
    for(int i=0;i<whisper_full_n_segments(ctx);i++){const char* t=whisper_full_get_segment_text(ctx,i);if(t)out+=t;}
    auto bytes=e->NewByteArray(static_cast<jsize>(out.size()));
    if(bytes)e->SetByteArrayRegion(bytes,0,static_cast<jsize>(out.size()),reinterpret_cast<const jbyte*>(out.data()));
    return bytes;
}
extern "C" JNIEXPORT void JNICALL
Java_com_videolingo_live_WhisperEngine_nativeClose(JNIEnv*,jobject,jlong h){
    if(h)whisper_free(reinterpret_cast<whisper_context*>(h));
}
