package com.videolingo.live;

/** Only disambiguate supported writing systems. Never guess from punctuation or digits. */
public final class Detected {
    public static String resolve(String requested,String language,String text){
        if(!requested.equals("auto"))return requested;
        int kana=0,hangul=0,han=0,latin=0;
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);
            if(c>='ぁ'&&c<='ゖ'||c>='ァ'&&c<='ヺ')kana++;
            if(c>='가'&&c<='힣')hangul++;
            if(c>='一'&&c<='鿿')han++;
            if(c>='A'&&c<='Z'||c>='a'&&c<='z')latin++;
        }
        if(kana>=2 && kana>hangul)return "ja";
        if(hangul>=2 && hangul>kana)return "ko";
        if(han>=4 && kana+hangul==0 && !language.equals("ja"))return "zh";
        return language;
    }
}
