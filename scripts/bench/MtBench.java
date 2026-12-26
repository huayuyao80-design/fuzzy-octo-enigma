package com.videolingo.live;
import java.io.File;
import java.util.Arrays;
public class MtBench {
    public static void main(String[] args)throws Exception{
        try(Japanese j=new Japanese(new File("mt-work"))){
            for(String s:args){
                long start=System.nanoTime();
                String out=j.translate(s);
                System.out.println("JA_ZH "+(System.nanoTime()-start)/1000000+" ms "+s+" => "+out+" "+Arrays.toString(j.tokenize(s)));
            }
        }
    }
}
