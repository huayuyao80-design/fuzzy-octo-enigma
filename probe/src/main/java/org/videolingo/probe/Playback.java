package org.videolingo.probe;
import android.app.Activity;
import android.os.Bundle;
import android.media.*;
import android.widget.TextView;
import android.view.*;
public class Playback extends Activity {
    private AudioTrack track;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TextView text=new TextView(this);
        text.setTextSize(24);
        text.setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        text.setPadding(30,30,30,290);
        text.setText("今日はどこに行きますか。");
        setContentView(text);
        try(java.io.InputStream in=getAssets().open("daily.pcm")){
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            byte[] buffer=new byte[16384];
            for(int n;(n=in.read(buffer))>0;)out.write(buffer,0,n);
            out.write(new byte[48000]);
            byte[] audio=out.toByteArray();
            track=new AudioTrack.Builder().setTransferMode(AudioTrack.MODE_STATIC)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_ALL).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(16000).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(audio.length).build();
            if(track.write(audio,0,audio.length)!=audio.length)throw new IllegalStateException();
            track.setLoopPoints(0,audio.length/2,-1);
            track.play();
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    @Override protected void onDestroy(){if(track!=null)track.release();super.onDestroy();}
}
