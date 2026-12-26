package com.videolingo.live;
import java.util.*;
import java.nio.*;
import java.nio.file.*;
import java.lang.management.ManagementFactory;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
public class WhisperEngine {
    static { System.loadLibrary("videolingo_whisper"); }
    native long nativeOpen(String path);
    native byte[] nativeRecognize(long handle,short[] pcm,String lang);
    native void nativeClose(long handle);
    long handle;
    String mode;
    String infer(short[] samples) {
        byte[] b=nativeRecognize(handle,samples,"auto");
        if (b==null) throw new IllegalStateException("inference");
        return new String(b,java.nio.charset.StandardCharsets.UTF_8);
    }
    static short[] pcm(String path)throws Exception{
        byte[] b=Files.readAllBytes(Paths.get(path));
        short[] a=new short[b.length/2];ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(a);
        return a;
    }
    static long now(){return System.nanoTime()/1000000;}
    public static void main(String[] args)throws Exception{new WhisperEngine().run(args);}
    void run(String[] args)throws Exception{
        handle=nativeOpen(args[0]);if(handle==0)throw new IllegalStateException("open");
        mode=args[1];
        try{
            if(mode.equals("soak")){soak(pcm(args[2]));return;}
            for(int i=2;i<args.length;i++){
                String path=args[i];short[] a=pcm(path);
                SpeechFrames.Cleaner filter=new SpeechFrames.Cleaner();
                if(mode.equals("fixed")){
                    for(int j=0;j+96000<=a.length;j+=96000){
                        short[] block=Arrays.copyOfRange(a,j,j+96000);
                        long sum=0;for(short x:block)sum+=Math.abs((int)x);
                        if(sum/96000>=35)record(path,j/16,(j+96000)/16,block,null);
                    }
                }else if(mode.equals("whole")){
                    for(int j=0;j<a.length;j+=480000){
                        int end=Math.min(a.length,j+480000);
                        record(path,j/16,end/16,Arrays.copyOfRange(a,j,end),null);
                    }
                }
                else{
                    SpeechFrames s=new SpeechFrames(Boolean.getBoolean("extended"),x->record(path,x.startMs,x.endMs,x.samples,filter));
                    s.feed(a);s.finish();
                }
            }
        }finally{nativeClose(handle);}
    }
    void record(String file,long start,long end,short[] data,SpeechFrames.Cleaner filter){
        long tic=now();String[] pair=infer(data).split("\\n",2);
        String value=pair[1].replaceAll("\\s+"," ").trim();
        if(filter!=null)pair[0]=Detected.resolve("auto",pair[0],value);
        if(filter!=null)value=filter.clean(value,start,end);
        System.out.printf("ROW\t%s\t%d\t%d\t%d\t%s\t%s%n",file,start,end,now()-tic,pair[0],value);
    }
    void soak(short[] a)throws Exception{
        ArrayBlockingQueue<SpeechFrames.Segment> q=new ArrayBlockingQueue<>(2);
        AtomicInteger drops=new AtomicInteger(),done=new AtomicInteger(),nonblank=new AtomicInteger();
        SpeechFrames s=new SpeechFrames(seg->{if(!q.offer(seg)){q.poll();drops.incrementAndGet();q.offer(seg);}});
        ExecutorService executor=Executors.newSingleThreadExecutor();
        Future<?> worker=executor.submit(()->{
            try{while(true){
                SpeechFrames.Segment seg=q.take();
                if(!infer(seg.samples).split("\\n",2)[1].isBlank())nonblank.incrementAndGet();
                done.incrementAndGet();
            }}catch(InterruptedException e){Thread.currentThread().interrupt();}
        });
        long start=now();
        try{
            for(int n=0;n<36000;n++){
                if(worker.isDone())worker.get();
                int o=(int)((n*1600L)%a.length);
                s.feed(Arrays.copyOfRange(a,o,o+1600));
                Thread.sleep(Math.max(0,start+(n+1)*100L-now()));
                if((n+1)%600==0){
                    String mem=Files.readAllLines(Paths.get("/proc/self/status")).stream().filter(l->l.startsWith("VmRSS")).findFirst().orElse("");
                    long cpu=((com.sun.management.OperatingSystemMXBean)ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime();
                    System.out.printf(Locale.ROOT,"SOAK minute=%d wall=%d done=%d nonblank=%d drops=%d cpu_cores=%.3f %s%n",(n+1)/600,now()-start,done.get(),nonblank.get(),drops.get(),cpu/1e6/(now()-start),mem);
                }
            }
            if(worker.isDone())worker.get();
            if(done.get()<1 || nonblank.get()<1)throw new IllegalStateException("empty");
        }finally{executor.shutdownNow();if(!executor.awaitTermination(60,TimeUnit.SECONDS))System.exit(2);}
    }
}
