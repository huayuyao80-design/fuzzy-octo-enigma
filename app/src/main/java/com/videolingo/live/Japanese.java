package com.videolingo.live;
import ai.onnxruntime.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;

/** Marian CPU inference with a bounded greedy decoder. No network or Android dependencies. */
public final class Japanese implements AutoCloseable {
    private final OrtEnvironment env=OrtEnvironment.getEnvironment();
    private final OrtSession encoder, decoder;
    private final Map<String,Integer> ids=new HashMap<>(90000);
    private final Map<String,Float> pieces=new HashMap<>(90000);
    private final String[] vocab=new String[65001];
    private final int kind, unk;
    private int maxPiece=1;
    private double penalty=0;
    private static String read(DataInputStream d)throws IOException{
        byte[] b=new byte[d.readUnsignedShort()];d.readFully(b);return new String(b,StandardCharsets.UTF_8);
    }
    public Japanese(File dir)throws Exception{
        try(DataInputStream d=new DataInputStream(new BufferedInputStream(new FileInputStream(new File(dir,"tokens.bin"))))){
            kind=d.readInt();unk=d.readInt();
            for(int n=d.readInt();n>0;n--){int i=d.readInt();String s=read(d);vocab[i]=s;ids.put(s,i);}
            for(int n=d.readInt();n>0;n--){
                String s=read(d);float score=d.readFloat();pieces.put(s,score);
                maxPiece=Math.max(maxPiece,s.length());penalty=Math.min(penalty,score);
            }
            penalty-=10;
        }
        try(OrtSession.SessionOptions o=new OrtSession.SessionOptions()){
            o.setIntraOpNumThreads(3);o.setInterOpNumThreads(1);
            o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT);
            encoder=env.createSession(new File(dir,"encoder_model.onnx").getPath(),o);
            try{decoder=env.createSession(new File(dir,"decoder_model.onnx").getPath(),o);}
            catch(Throwable e){encoder.close();throw e;}
        }
    }
    private List<String> split(String s){
        ArrayList<String> a=new ArrayList<>();
        if(kind==2){
            for(int i=0;i<s.length();){int j=s.offsetByCodePoints(i,1);a.add(s.substring(i,j));i=j;}
            while(a.size()>1){
                int at=-1; float best=Float.NEGATIVE_INFINITY;
                for(int i=0;i+1<a.size();i++){
                    Float x=pieces.get(a.get(i)+a.get(i+1));
                    if(x!=null && x>best){at=i;best=x;}
                }
                if(at<0)break;
                a.set(at,a.get(at)+a.remove(at+1));
            }
        } else {
            int len=s.length();
            double[] best=new double[len+1];int[] prev=new int[len+1];
            Arrays.fill(best,Double.NEGATIVE_INFINITY);best[0]=0;
            for(int i=0;i<len;i++){
                if(Double.isInfinite(best[i]))continue;
                int next=s.offsetByCodePoints(i,1);
                for(int j=next;j<=Math.min(i+maxPiece,len);j++){
                    Float score=pieces.get(s.substring(i,j));
                    if(score==null && j!=next)continue;
                    double x=best[i]+(score==null?penalty:score);
                    if(x>best[j]){prev[j]=i;best[j]=x;}
                }
            }
            for(int j=len;j>0;j=prev[j])a.add(s.substring(prev[j],j));
            Collections.reverse(a);
        }
        return a;
    }
    public long[] tokenize(String raw){
        String s=Normalizer.normalize(raw,Normalizer.Form.NFKC).trim().replaceAll("\\s+","▁");
        List<String> l=split("▁"+s);
        long[] tok=new long[l.size()+1];
        int n=0;
        for(String p:l){int id=ids.getOrDefault(p,unk);if(id==unk&&n>0&&tok[n-1]==unk)continue;tok[n++]=id;}
        return Arrays.copyOf(tok,n+1);
    }
    private OnnxTensor tensor(long[] x)throws OrtException{
        return OnnxTensor.createTensor(env,LongBuffer.wrap(x),new long[]{1,x.length});
    }
    public String translate(String raw)throws Exception{
        StringBuilder out=new StringBuilder();
        for(int i=0;i<raw.length();){
            int end=Math.min(raw.length(),i+68);
            if(end<raw.length()){
                for(int n=end-1;n>i+16;n--)if("。！？、".indexOf(raw.charAt(n))>=0){end=n+1;break;}
                if(Character.isHighSurrogate(raw.charAt(end-1)))end--;
            }
            out.append(decode(raw.substring(i,end)));i=end;
        }
        String result=out.toString().trim();
        if(result.isEmpty())throw new IOException("空译文");
        return result;
    }
    private String decode(String raw)throws Exception{
        long[] x=tokenize(raw),mask=new long[x.length];Arrays.fill(mask,1);
        StringBuilder result=new StringBuilder();
        try(OnnxTensor input=tensor(x);OnnxTensor attention=tensor(mask)){
            Map<String,OnnxTensor> feed=new HashMap<>();
            feed.put("input_ids",input);feed.put("attention_mask",attention);
            try(OrtSession.Result enc=encoder.run(feed)){
                feed.remove("attention_mask");
                feed.put("encoder_attention_mask",attention);
                feed.put("encoder_hidden_states",(OnnxTensor)enc.get(0));
                long[] target=new long[Math.min(96,16+3*x.length)];target[0]=65000;
                for(int step=1;step<target.length;step++){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                    try(OnnxTensor tokens=tensor(Arrays.copyOf(target,step))){
                        feed.put("input_ids",tokens);
                        try(OrtSession.Result dec=decoder.run(feed)){
                            OnnxTensor logits=(OnnxTensor)dec.get(0);
                            FloatBuffer scores=logits.getFloatBuffer();
                            int off=scores.limit()-65001,id=0;
                            float top=scores.get(off);
                            for(int k=1;k<65000;k++){float v=scores.get(off+k);if(v>top){top=v;id=k;}}
                            if(id==0)break;
                            target[step]=id;
                            if(step>=4 && id==target[step-1] && id==target[step-2] && id==target[step-3])break;
                            if(id!=unk && vocab[id]!=null)result.append(vocab[id]);
                        }
                    }
                }
            }
        }
        return result.toString().replace('▁',' ').trim();
    }
    public void close()throws OrtException{try{decoder.close();}finally{encoder.close();}}
}
