package com.ecole.gestion_scolaire.termevaluation;

import java.awt.Color;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.apache.pdfbox.cos.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.pdmodel.documentinterchange.markedcontent.PDPropertyList;
import org.apache.pdfbox.pdmodel.graphics.image.*;

/** Real selectable PDF text, including Arabic. Report rows are never truncated to the UI page size. */
public final class SurveyReportPdf {
    private SurveyReportPdf(){}
    private static final float W=PDRectangle.A4.getWidth(),H=PDRectangle.A4.getHeight(),M=38,WIDTH=W-2*M;
    private static final Color NAVY=new Color(16,43,69), BLUE=new Color(26,73,112), PALE=new Color(232,241,248), INK=new Color(24,41,57), MUTED=new Color(86,106,122);
    private static final Map<String,String> labels=Map.ofEntries(
        Map.entry("TEACHING","Enseignement"),Map.entry("SERVICES","Services"),Map.entry("ALL","Toutes les catégories"),
        Map.entry("CANTEEN","Restauration"),Map.entry("HYGIENE","Hygiène et propreté"),Map.entry("ADMINISTRATION","Accueil et administration"),
        Map.entry("ORGANIZATION","Organisation scolaire"),Map.entry("DISCIPLINE","Discipline et climat scolaire"),
        Map.entry("COMMUNICATION","Communication avec les familles"),Map.entry("TRANSPORT","Transport scolaire"),
        Map.entry("PARENT","Parents"),Map.entry("STUDENT","Élèves"),Map.entry("PR","Primaire"),Map.entry("CO","Collège"),Map.entry("LY","Lycée"));
    public static String label(String code){return labels.getOrDefault(code,code);}
    private static String value(Map<String,Object> r,String key){return Objects.toString(r.get(key),"");}
    private static String labelOf(Map<String,Object> r){
        var parts=new ArrayList<String>();
        for(String k:List.of("cycle_name","class_name","teacher_name","subject_name","service_code","respondent","category")){
            String s=value(r,k);if(!s.isBlank())parts.add(label(s));
        }
        return parts.isEmpty()?"Ensemble":String.join(" · ",parts);
    }
    private static String number(Map<String,Object> r,String key){Object v=r.get(key);return v==null?"—":v instanceof Number n?new java.text.DecimalFormat("0.##",java.text.DecimalFormatSymbols.getInstance(Locale.FRANCE)).format(n):v.toString();}
    @SuppressWarnings("unchecked")
    private static List<Map<String,Object>> rows(Map<String,Object> data,String key){return data.get(key) instanceof List<?> l?(List<Map<String,Object>>)l:List.of();}
    @SuppressWarnings("unchecked")
    private static Map<String,Object> map(Map<String,Object> data,String key){return data.get(key) instanceof Map<?,?> m?(Map<String,Object>)m:Map.of();}
    public static byte[] comments(String title,String scope,int threshold,List<Map<String,Object>> comments){
        try(Painter p=new Painter("Commentaires de satisfaction")){
            p.intro(title,scope,threshold);
            p.paragraph(comments.size()+" commentaire(s) exporté(s).",12,true,NAVY);
            if(comments.isEmpty())p.paragraph("Aucun commentaire visible dans ce périmètre.",11,false,MUTED);
            int i=0;
            for(var c:comments){
                p.ensure(60);p.heading((++i)+"  ·  "+label(value(c,"category")));
                var metadata=new ArrayList<String>();
                for(String k:List.of("class_name","subject_name","teacher_name"))if(!value(c,k).isBlank())metadata.add(value(c,k));
                if(!metadata.isEmpty())p.paragraph(String.join(" · ",metadata),10,true,MUTED);
                p.paragraph(value(c,"body"),11,false,INK);
                p.y-=9;
            }
            return p.bytes();
        }catch(IOException e){throw new IllegalStateException("Impossible de produire le PDF des commentaires.",e);}
    }
    public static byte[] statistics(String title,String scope,Map<String,Object> data){
        try(Painter p=new Painter("Résultats de l’enquête de satisfaction")){
            p.intro(title,scope,((Number)data.getOrDefault("minimumResponses",0)).intValue());
            var participation=map(data,"participation");var o=map(data,"overview");
            p.heading("Synthèse");
            p.paragraph("Formulaires : "+number(participation,"responses")+"   |   Parents : "+number(participation,"parents")+"   |   Élèves : "+number(participation,"students"),11,true,NAVY);
            p.paragraph("Réponses notées : "+number(o,"responses")+"   |   Notes déposées : "+number(o,"ratings"),10,false,MUTED);
            p.paragraph("Moyenne : "+(Boolean.TRUE.equals(o.get("sufficient"))?number(o,"average")+" / 10":"Non affichée (seuil de confidentialité)"),15,true,BLUE);
            p.paragraph("Avis favorables : "+(Boolean.TRUE.equals(o.get("sufficient"))?number(o,"positive_rate")+" %":"—"),11,false,INK);
            p.heading("Répartition des notes déposées");
            var distribution=rows(data,"scoreDistribution");
            if(distribution.isEmpty())p.paragraph("Distribution non disponible dans ce périmètre.",10,false,MUTED);
            else{
                double max=distribution.stream().mapToDouble(r->r.get("ratings") instanceof Number n?n.doubleValue():0).max().orElse(0);
                p.ensure(distribution.size()*20+8);
                for(var r:distribution){
                    p.ensure(20);p.text(number(r,"score")+"/10",M,p.y-11,10,true,NAVY);
                    double count=r.get("ratings") instanceof Number n?n.doubleValue():0;
                    p.rect(M+64,p.y-2,WIDTH-155,11,PALE);
                    if(max>0&&count>0)p.rect(M+64,p.y-2,(float)((WIDTH-155)*count/max),11,BLUE);
                    p.text(number(r,"ratings"),W-M-72,p.y-11,10,false,INK);p.y-=20;
                }
            }
            var sections=new LinkedHashMap<String,String>();
            sections.put("byCycle","Par cycle");sections.put("byClass","Par classe");sections.put("byTeacher","Par enseignant");sections.put("byTeacherClass","Par enseignant et classe");sections.put("bySubject","Par matière");sections.put("byTeacherSubjectClass","Par enseignant, matière et classe");sections.put("byService","Par service");sections.put("byServiceClass","Par service et classe");sections.put("byRespondent","Par type de répondant");sections.put("byCategory","Par catégorie");sections.put("byClassCategory","Par classe et catégorie");
            for(var section:sections.entrySet()){
                var list=rows(data,section.getKey());if(list.isEmpty())continue;
                p.ensure(64);p.heading(section.getValue());
                p.tableHeader("Périmètre","Réponses","Moy. /10","Favorables");
                for(var r:list){
                    boolean visible=Boolean.TRUE.equals(r.get("sufficient"));
                    p.tableRow(labelOf(r),number(r,"responses"),visible?number(r,"average"):"—",visible?number(r,"positive_rate")+" %":"—");
                }
            }
            var byClass=rows(data,"participationByClass");
            if(!byClass.isEmpty()){p.ensure(64);p.heading("Participation par classe");p.tableHeader("Classe","Total","Parents","Élèves");for(var r:byClass)p.tableRow(labelOf(r),number(r,"responses"),number(r,"parents"),number(r,"students"));}
            p.heading("Lecture des résultats");
            p.paragraph("Chaque formulaire anonyme a le même poids dans la moyenne du périmètre. Un avis est favorable si sa moyenne est supérieure ou égale à 8/10. Les tirets signalent une donnée masquée ou absente. La participation compte les formulaires, la distribution compte les notes déposées. Les résultats décrivent les avis reçus ; ils ne constituent pas une mesure objective de qualité.",10,false,MUTED);
            return p.bytes();
        }catch(IOException e){throw new IllegalStateException("Impossible de produire le PDF des statistiques.",e);}
    }
    private static final class Painter implements AutoCloseable{
        final PDDocument doc=new PDDocument();final PDFont regular,bold;final String title;PDPageContentStream cs;PDImageXObject logo;float y;int page=0;String[] tableHeaders;
        Painter(String title)throws IOException{
            this.title=title;regular=font("/fonts/DejaVuSans.ttf");bold=font("/fonts/DejaVuSans-Bold.ttf");
            try(InputStream in=SurveyReportPdf.class.getResourceAsStream("/sls-logo.png")){if(in!=null){var im=ImageIO.read(in);if(im!=null)logo=LosslessFactory.createFromImage(doc,im);}}newPage();
        }
        PDFont font(String path)throws IOException{try(InputStream in=SurveyReportPdf.class.getResourceAsStream(path)){if(in==null)throw new IOException("Police PDF introuvable");return PDType0Font.load(doc,in);}}
        PDFont font(boolean b){return b?bold:regular;}
        static String clean(String s){return s==null?"":s.replace("\r\n","\n").replace('\r','\n').replace('\t',' ').replaceAll("[\\p{Cntrl}&&[^\\n]]","");}
        String display(String logical,boolean b)throws IOException{
            String v=ArabicPdfText.visual(logical,false);PDFont f=font(b);
            try{f.getStringWidth(v);return v;}catch(IllegalArgumentException ex){
                StringBuilder safe=new StringBuilder();for(int cp:v.codePoints().toArray()){String c=Character.toString(cp);try{f.getStringWidth(c);safe.append(c);}catch(IllegalArgumentException unsupported){safe.append("□");}}return safe.toString();
            }
        }
        float width(String s,float size,boolean b)throws IOException{return font(b).getStringWidth(display(s,b))*size/1000f;}
        List<String> wrap(String s,float available,float size,boolean b)throws IOException{
            var out=new ArrayList<String>();for(String para:clean(s).split("\\n",-1)){
                if(para.isBlank()){out.add("");continue;}String line="";
                for(String word:para.strip().split("\\s+")){
                    String candidate=line.isEmpty()?word:line+" "+word;
                    if(width(candidate,size,b)<=available){line=candidate;continue;}
                    if(!line.isEmpty()){out.add(line);line="";}
                    for(int cp:word.codePoints().toArray()){
                        String next=line+Character.toString(cp);
                        if(!line.isEmpty()&&width(next,size,b)>available){out.add(line);line="";}
                        line+=Character.toString(cp);
                    }
                }if(!line.isEmpty())out.add(line);
            }return out.isEmpty()?List.of(""):out;
        }
        void rect(float x,float top,float w,float h,Color c)throws IOException{cs.setNonStrokingColor(c);cs.addRect(x,top-h,w,h);cs.fill();}
        void text(String logical,float x,float baseline,float size,boolean b,Color color)throws IOException{
            logical=clean(logical).replace('\n',' ');if(logical.isEmpty())return;String v=display(logical,b);boolean marked=!logical.equals(v);
            if(marked){var dict=new COSDictionary();dict.setItem(COSName.getPDFName("ActualText"),new COSString(logical));cs.beginMarkedContent(COSName.getPDFName("Span"),PDPropertyList.create(dict));}
            cs.beginText();cs.setFont(font(b),size);cs.setNonStrokingColor(color);cs.newLineAtOffset(x,baseline);cs.showText(v);cs.endText();if(marked)cs.endMarkedContent();
        }
        void newPage()throws IOException{
            if(cs!=null)cs.close();PDPage next=new PDPage(PDRectangle.A4);doc.addPage(next);cs=new PDPageContentStream(doc,next);page++;
            if(logo!=null)cs.drawImage(logo,M,H-70,35,35);
            text("GROUPE SCOLAIRE SCIENCES ET LETTRES",M+(logo==null?0:45),H-48,11,true,NAVY);
            text("Document administratif confidentiel",M+(logo==null?0:45),H-63,9,false,MUTED);
            rect(M,H-80,WIDTH,2,BLUE);
            text(title,M,H-104,15,true,NAVY);
            rect(M,44,WIDTH,1,PALE);text("Sciences et Lettres  ·  Enquête et distinction",M,29,9,false,MUTED);text("Page "+page,W-M-56,29,9,false,MUTED);
            y=H-125;
        }
        void ensure(float need)throws IOException{if(y-need<52)newPage();}
        void paragraph(String s,float size,boolean b,Color color)throws IOException{
            float leading=size+5;for(String line:wrap(s,WIDTH,size,b)){ensure(leading);text(line,M,y-size,size,b,color);y-=leading;}y-=5;
        }
        void heading(String s)throws IOException{tableHeaders=null;ensure(34);rect(M,y,WIDTH,24,PALE);text(s,M+8,y-16,11,true,NAVY);y-=31;}
        void intro(String campaign,String scope,int threshold)throws IOException{
            paragraph(campaign,13,true,NAVY);paragraph(scope,10,false,MUTED);paragraph("Seuil de confidentialité : "+threshold+" réponses. Les données sous le seuil applicable ne sont pas exportées.",10,false,MUTED);
        }
        void tableHeader(String a,String b,String c,String d)throws IOException{
            tableHeaders=new String[]{a,b,c,d};drawHeader();
        }
        void drawHeader()throws IOException{
            ensure(23);rect(M,y,WIDTH,22,BLUE);float start=M+WIDTH-206;
            text(tableHeaders[0],M+5,y-14,10,true,Color.WHITE);
            for(int i=1;i<4;i++)text(tableHeaders[i],start+(i-1)*69,y-14,9,true,Color.WHITE);
            y-=22;
        }
        void tableRow(String name,String a,String b,String c)throws IOException{
            List<String> lines=wrap(name,WIDTH-216,10,false);
            int n=0;
            do{
                if(y-27<52){newPage();drawHeader();}
                int take=Math.min(lines.size()-n,Math.max(1,(int)((y-52-8)/15)));
                float height=take*15+8;
                rect(M,y,WIDTH,.5f,PALE);
                for(int i=0;i<take;i++)text(lines.get(n+i),M+5,y-14-i*15,10,false,INK);
                if(n==0){float start=M+WIDTH-206;text(a,start,y-14,10,false,INK);text(b,start+69,y-14,10,true,NAVY);text(c,start+138,y-14,10,false,INK);}
                y-=height;n+=take;
            }while(n<lines.size());
        }
        byte[] bytes()throws IOException{cs.close();cs=null;var out=new ByteArrayOutputStream();doc.save(out);return out.toByteArray();}
        @Override public void close()throws IOException{try{if(cs!=null)cs.close();}finally{doc.close();}}
    }
}
