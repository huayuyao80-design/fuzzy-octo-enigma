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
            if(bilingual && c.source.isNotBlank() && c.source!=c.translated)append(c.source.replace(Regex("[\\r\\n]+")," ")).append('\n')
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

object SrtImport {
    private fun millis(s:String):Long{
        val v=s.split(':',',','.').map{it.toLong()}
        require(v.size==4 && v[1] in 0..59 && v[2] in 0..59)
        return ((v[0]*60+v[1])*60+v[2])*1000+v[3]
    }
    fun parse(s:String):List<Caption>{
        require(s.length<=2_000_000)
        val time=Regex("(\\d{2,4}:\\d{2}:\\d{2}[,.]\\d{3})\\s*-->\\s*(\\d{2,4}:\\d{2}:\\d{2}[,.]\\d{3})")
        return s.replace("\r","").trim().split(Regex("\n[ \\t]*\n+")).mapNotNull{block->
            val lines=block.lines()
            val at=lines.indexOfFirst{time.matches(it.trim())}
            if(at<0 || at==lines.lastIndex)return@mapNotNull null
            val m=time.matchEntire(lines[at].trim())!!
            val a=millis(m.groupValues[1]);val b=millis(m.groupValues[2])
            if(b<=a)return@mapNotNull null
            val text=lines.drop(at+1)
            Caption(a,b,if(text.size>1)text.first().take(1000) else "",text.takeLast(if(text.size>1)text.size-1 else 1).joinToString(" ").take(1000),"srt")
        }.takeLast(500)
    }
}
