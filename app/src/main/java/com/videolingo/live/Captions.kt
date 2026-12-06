package com.videolingo.live

import java.util.Locale

data class Caption(val start:Long,val end:Long,val source:String,val translated:String,val lang:String)
data class Utterance(val start:Long,val end:Long,val text:String,val lang:String)
data class Guess(val lang:String,val text:String,val confidence:Double,val words:Int)

object CaptionLogic {
    fun stamp(ms:Long):String {
        val t=ms.coerceAtLeast(0)
        return String.format(Locale.US,"%02d:%02d:%02d,%03d",t/3600000,(t/60000)%60,(t/1000)%60,t%1000)
    }
    fun srt(items:List<Caption>,bilingual:Boolean):String = buildString {
        var previous=0L
        items.sortedBy{it.start}.forEachIndexed { i,c ->
            val start=maxOf(previous,c.start)
            val end=maxOf(start+1,c.end)
            append(i+1).append('\n').append(stamp(start)).append(" --> ").append(stamp(end)).append('\n')
            if(bilingual)append(c.source.replace(Regex("[\\r\\n]+")," ")).append('\n')
            append(c.translated.replace(Regex("[\\r\\n]+")," ")).append("\n\n")
            previous=end
        }
    }
    // Confidence values are not calibrated across Vosk language models.
    fun choose(candidates:List<Guess>):Guess? {
        val ranked=candidates.filter{it.words>0 && it.text.isNotBlank() && it.confidence.isFinite()}.sortedByDescending{it.confidence}
        val first=ranked.firstOrNull()?:return null
        if(first.confidence<0.60 || (ranked.size>1 && first.confidence-ranked[1].confidence<0.08))return null
        return first
    }
}
