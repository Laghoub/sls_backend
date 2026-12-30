package com.ecole.gestion_scolaire.termevaluation;

import java.text.Bidi;
import java.text.Normalizer;
import java.util.*;

/** Shapes Arabic for PDFBox's low-level text API; actual logical text is retained by the caller. */
final class ArabicPdfText {
    private ArabicPdfText() {}
    private record Forms(String isolated,String terminal,String initial,String medial) {}
    private static final Map<Integer,Forms> FORMS=new HashMap<>();
    private static final Map<Integer,Forms> LAM_ALEF=new HashMap<>();
    static {
        for(int cp=0xFB50;cp<=0xFEFC;cp++){
            if(cp>0xFDFF && cp<0xFE70)continue;
            String name=Character.getName(cp);
            if(name==null || !name.startsWith("ARABIC "))continue;
            int form=name.endsWith("ISOLATED FORM")?0:name.endsWith("FINAL FORM")?1:name.endsWith("INITIAL FORM")?2:name.endsWith("MEDIAL FORM")?3:-1;
            if(form<0)continue;
            String glyph=Character.toString(cp);
            int[] n=Normalizer.normalize(glyph,Normalizer.Form.NFKC).codePoints().toArray();
            if(n.length==1 && Character.isLetter(n[0]))put(FORMS,n[0],glyph,form);
            else if(n.length==2 && n[0]==0x644 && Set.of(0x622,0x623,0x625,0x627).contains(n[1]))put(LAM_ALEF,n[1],glyph,form);
        }
    }
    private static void put(Map<Integer,Forms> map,int cp,String glyph,int f){
        Forms old=map.getOrDefault(cp,new Forms(null,null,null,null));
        // Prefer normal Arabic presentation forms to ornamental isolated variants.
        map.put(cp,new Forms(f==0?glyph:old.isolated,f==1?glyph:old.terminal,f==2?glyph:old.initial,f==3?glyph:old.medial));
    }
    private static boolean mark(int cp){int t=Character.getType(cp);return t==Character.NON_SPACING_MARK||t==Character.COMBINING_SPACING_MARK||t==Character.ENCLOSING_MARK;}
    private static boolean joinsBefore(int cp){Forms f=FORMS.get(cp);return cp==0x640||f!=null&&(f.terminal!=null||f.medial!=null);}
    private static boolean joinsAfter(int cp){Forms f=FORMS.get(cp);return cp==0x640||f!=null&&(f.initial!=null||f.medial!=null);}
    private static int mirror(int cp){return switch(cp){case '('->')'; case ')'->'(';case '['->']';case ']'->'[';case '{'->'}';case '}'->'{';case '<'->'>';case '>'->'<'; default->cp;};}
    private record Cluster(int cp,int index,String marks){}
    static String visual(String text,boolean rtl){
        if(text==null||text.isEmpty())return "";
        // Bidi uses the original logical text, not the presentation glyphs.
        boolean hasRtl=text.codePoints().anyMatch(cp->Character.getDirectionality(cp)==Character.DIRECTIONALITY_RIGHT_TO_LEFT
                ||Character.getDirectionality(cp)==Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC);
        Bidi bidi=new Bidi(text,rtl&&hasRtl?Bidi.DIRECTION_RIGHT_TO_LEFT:Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT);
        List<Cluster> units=new ArrayList<>();
        for(int k=0;k<text.length();){
            int cp=text.codePointAt(k),start=k;k+=Character.charCount(cp);
            StringBuilder tail=new StringBuilder();
            while(k<text.length()&&mark(text.codePointAt(k))){int m=text.codePointAt(k);tail.appendCodePoint(m);k+=Character.charCount(m);}
            units.add(new Cluster(cp,start,tail.toString()));
        }
        List<String> glyphs=new ArrayList<>();List<Byte> levels=new ArrayList<>();
        for(int i=0;i<units.size();i++){
            Cluster u=units.get(i);int cp=u.cp();
            int previous=i==0?-1:units.get(i-1).cp(),next=i+1<units.size()?units.get(i+1).cp():-1;
            boolean before=joinsAfter(previous)&&joinsBefore(cp),after=joinsAfter(cp)&&joinsBefore(next);
            byte level=(byte)bidi.getLevelAt(u.index());
            String g=null,marks=u.marks();
            if(cp==0x644&&LAM_ALEF.containsKey(next)){
                Forms f=LAM_ALEF.get(next);g=before?f.terminal:f.isolated;
                if(g!=null){marks+=units.get(i+1).marks();i++;}
            }
            if(g==null){
                Forms f=FORMS.get(cp);
                if(f!=null)g=before&&after?f.medial:before?f.terminal:after?f.initial:f.isolated;
                if(g==null)g=Character.toString((level&1)!=0?mirror(cp):cp);
            }
            if(Character.getType(cp)==Character.FORMAT)continue;
            glyphs.add(g+marks);levels.add(level);
        }
        Object[] visual=glyphs.toArray();byte[] order=new byte[levels.size()];
        for(int i=0;i<order.length;i++)order[i]=levels.get(i);
        if(order.length>0)Bidi.reorderVisually(order,0,visual,0,order.length);
        StringBuilder out=new StringBuilder();for(Object g:visual)out.append(g);return out.toString();
    }
}
