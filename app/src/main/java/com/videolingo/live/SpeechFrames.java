package com.videolingo.live;

import java.util.Arrays;
import java.util.function.Consumer;

/** Streaming amplitude/zero-crossing VAD on 20 ms mono 16 kHz frames. No raw audio on disk. */
public final class SpeechFrames {
    public static final class Segment {
        public final long startMs, endMs;
        public final short[] samples;
        private Segment(long end,short[] data){
            startMs=(end-data.length)/16;
            endMs=end/16;
            samples=data;
        }
    }
    private static final int FRAME=320, MAX=108800, OVERLAP=6400, LEAD=3840;
    private final Consumer<Segment> sink;
    private final short[] frame=new short[FRAME], buffer;
    private int used, offset, consecutive, quiet, voiced;
    private long clock;
    private double floor=24;
    private boolean active;
    public SpeechFrames(Consumer<Segment> sink){this(false,sink);}
    public SpeechFrames(boolean extended,Consumer<Segment> sink){
        this.sink=sink;
        this.buffer=new short[extended?140800:MAX];
    }
    public void feed(short[] data){
        for(short x:data){
            frame[offset++]=x;
            if(offset==FRAME){offset=0; clock+=FRAME; process();}
        }
    }
    private void process(){
        double sum=0;
        int flips=0;
        for(int i=0;i<FRAME;i++){
            sum+=(double)frame[i]*frame[i];
            if(i>0 && (frame[i]<0)!=(frame[i-1]<0)) flips++;
        }
        double level=Math.sqrt(sum/FRAME);
        boolean voice=level>Math.max(52,floor*(active?1.65:2.5)) && flips>=1 && flips<135;
        if(!active && !voice) floor=Math.max(12,Math.min(320,floor*0.93+level*0.07));
        if(!active && used>=LEAD){
            System.arraycopy(buffer,used-LEAD+FRAME,buffer,0,LEAD-FRAME);
            used=LEAD-FRAME;
        }
        System.arraycopy(frame,0,buffer,used,FRAME); used+=FRAME;
        if(!active){
            consecutive=voice?consecutive+1:0;
            if(consecutive<3)return;
            active=true; voiced=consecutive-1;
        }
        if(voice){voiced++;quiet=0;} else quiet++;
        if(quiet>=23 || used==buffer.length){
            boolean carry=used==buffer.length && quiet<10;
            emit();
            if(carry){
                System.arraycopy(buffer,buffer.length-OVERLAP,buffer,0,OVERLAP);
                used=OVERLAP;active=true;
            }
        }
    }
    private void emit(){
        if(voiced>=10) sink.accept(new Segment(clock,Arrays.copyOf(buffer,used)));
        used=quiet=voiced=consecutive=0;active=false;
    }
    public void finish(){
        if(offset!=0){Arrays.fill(frame,offset,FRAME,(short)0);clock+=FRAME;offset=0;process();}
        emit();
    }
    public static final class Cleaner {
        private long lastEnd=-1;
        private String previous="";
        public String clean(String text,long start,long end){
            String t=text.trim();
            if(t.isEmpty() || t.matches("(?i)[（(【\\[].{0,22}[）)】\\]]|[.。…、!！?？\\s]+|♪.*|(?i:music|silence|applause)"))return "";
            if(start<lastEnd){
                if(t.equals(previous))return "";
                for(int n=Math.min(24,Math.min(previous.length(),t.length()));n>=3;n--){
                    if(previous.regionMatches(previous.length()-n,t,0,n)){
                        t=t.substring(n).trim();break;
                    }
                }
            }
            if(!t.isEmpty()){lastEnd=end;previous=t;}
            return t;
        }
    }
}
