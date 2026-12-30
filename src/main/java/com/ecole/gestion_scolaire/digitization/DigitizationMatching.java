package com.ecole.gestion_scolaire.digitization;

import java.util.Map;

/** A rough ranking aid, never an identity proof or an automatic association. */
public final class DigitizationMatching {
    private static final Map<Character,String> AR=Map.ofEntries(
        Map.entry('ا',"a"),Map.entry('أ',"a"),Map.entry('إ',"a"),Map.entry('آ',"a"),Map.entry('ب',"b"),
        Map.entry('ت',"t"),Map.entry('ث',"th"),Map.entry('ج',"dj"),Map.entry('ح',"h"),Map.entry('خ',"kh"),
        Map.entry('د',"d"),Map.entry('ذ',"dh"),Map.entry('ر',"r"),Map.entry('ز',"z"),Map.entry('س',"s"),
        Map.entry('ش',"ch"),Map.entry('ص',"s"),Map.entry('ض',"d"),Map.entry('ط',"t"),Map.entry('ظ',"z"),
        Map.entry('ع',"a"),Map.entry('غ',"gh"),Map.entry('ف',"f"),Map.entry('ق',"k"),Map.entry('ك',"k"),
        Map.entry('ل',"l"),Map.entry('م',"m"),Map.entry('ن',"n"),Map.entry('ه',"h"),Map.entry('و',"ou"),
        Map.entry('ي',"y"),Map.entry('ى',"a"),Map.entry('ة',"a"),Map.entry('ء',"a"),Map.entry('ؤ',"ou"),Map.entry('ئ',"y")
    );
    private DigitizationMatching(){}
    static String skeleton(String input){
        StringBuilder b=new StringBuilder();
        for(char c:DigitizationFiles.normalized(input).toCharArray())b.append(AR.getOrDefault(c,String.valueOf(c)));
        String s=b.toString().replace("dj","j").replace("ch","x").replace("sh","x").replace("kh","k").replace("gh","g")
            .replace("q","k").replace("ph","f").replaceAll("[aeiouy]","").replaceAll("[^a-z]","").replaceAll("(.)\\1+","$1");
        return s;
    }
    private static int similarity(String a,String b){
        a=skeleton(a);b=skeleton(b);
        if(a.isEmpty()||b.isEmpty())return 0;
        int[] previous=new int[b.length()+1];for(int j=0;j<previous.length;j++)previous[j]=j;
        for(int i=1;i<=a.length();i++){
            int[] current=new int[b.length()+1];current[0]=i;
            for(int j=1;j<=b.length();j++)current[j]=Math.min(Math.min(current[j-1]+1,previous[j]+1),previous[j-1]+(a.charAt(i-1)==b.charAt(j-1)?0:1));
            previous=current;
        }
        return (int)Math.round(100.0*(1.0-(double)previous[b.length()]/Math.max(a.length(),b.length())));
    }
    public static int score(String arLast,String arFirst,String frLast,String frFirst,boolean birthMatch,boolean birthConflict){
        if(birthConflict)return 0;
        int last=similarity(arLast,frLast),first=similarity(arFirst,frFirst);
        // Birth match boosts the rank, but a score is deliberately not a probability.
        return Math.min(100,(int)Math.round(last*.55+first*.45)*(birthMatch?80:100)/100+(birthMatch?20:0));
    }
}
