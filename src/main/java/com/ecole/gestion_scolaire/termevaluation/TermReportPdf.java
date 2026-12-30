package com.ecole.gestion_scolaire.termevaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ecole.gestion_scolaire.digitization.BulletinRules;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.documentinterchange.markedcontent.PDPropertyList;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import java.awt.Color;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.*;
import java.util.*;

/** Two-language, selectable-text PDF generated exclusively from published snapshots. */
public final class TermReportPdf {
    private TermReportPdf(){}
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final float W=PDRectangle.A4.getWidth(),H=PDRectangle.A4.getHeight(),M=23,WIDTH=W-2*M,BOTTOM=42;
    private static final Color NAVY=new Color(16,43,69), BLUE=new Color(26,73,112), PALE_BLUE=new Color(206,225,242),
        HEADER=new Color(225,234,242), LIGHT=new Color(242,246,250), BORDER=new Color(174,190,204), TEXT=new Color(22,35,48);
    private static final float SIZE=10, LEADING=12.4f, PAD=3.8f;
    private static final String[] BEHAVIOR={"BEHAVIOR","RESPECT","RULES","PEERS","ATTENTION","PARTICIPATION"};
    private static final String[] WORK={"EXERCISES","HOMEWORK","PREPARATION","AUTONOMY","EFFORT","LEVEL"};
    private static final Map<String,String> FR=Map.ofEntries(
        Map.entry("BEHAVIOR","Comportement général"),Map.entry("RESPECT","Respect des enseignants"),
        Map.entry("RULES","Respect du règlement"),Map.entry("PEERS","Relations avec les camarades"),
        Map.entry("ATTENTION","Attention pendant les cours"),Map.entry("PARTICIPATION","Participation en classe"),
        Map.entry("EXERCISES","Réalisation des exercices"),Map.entry("HOMEWORK","Devoirs à domicile"),
        Map.entry("PREPARATION","Préparation des cours"),Map.entry("AUTONOMY","Autonomie"),
        Map.entry("EFFORT","Efforts fournis"),Map.entry("LEVEL","Niveau scolaire"),
        Map.entry("DIFFICULTY","Difficultés constatées"),Map.entry("RECOMMENDATION","Recommandations"));
    private static final Map<String,String> AR=Map.ofEntries(
        Map.entry("BEHAVIOR","السلوك العام"),Map.entry("RESPECT","احترام الأساتذة"),
        Map.entry("RULES","احترام النظام الداخلي"),Map.entry("PEERS","العلاقات مع الزملاء"),
        Map.entry("ATTENTION","الانتباه أثناء الدرس"),Map.entry("PARTICIPATION","المشاركة في القسم"),
        Map.entry("EXERCISES","إنجاز التمارين"),Map.entry("HOMEWORK","الواجبات المنزلية"),
        Map.entry("PREPARATION","التحضير للدروس"),Map.entry("AUTONOMY","الاستقلالية"),
        Map.entry("EFFORT","الجهود المبذولة"),Map.entry("LEVEL","المستوى الدراسي"),
        Map.entry("DIFFICULTY","الصعوبات الملاحظة"),Map.entry("RECOMMENDATION","التوصيات"));
    private static final Map<String,String> SUBJECT_AR=Map.ofEntries(
        Map.entry("arabic","اللغة العربية"),Map.entry("ar","اللغة العربية"),Map.entry("fr","اللغة الفرنسية"),
        Map.entry("french","اللغة الفرنسية"),Map.entry("en","اللغة الإنجليزية"),Map.entry("english","اللغة الإنجليزية"),
        Map.entry("math","الرياضيات"),Map.entry("physics","العلوم الفيزيائية"),Map.entry("science","علوم الطبيعة والحياة"),
        Map.entry("svt","علوم الطبيعة والحياة"),Map.entry("islam","التربية الإسلامية"),Map.entry("history","التاريخ والجغرافيا"),
        Map.entry("civic","التربية المدنية"),Map.entry("civil","التربية المدنية"),Map.entry("amazigh","اللغة الأمازيغية"),
        Map.entry("tamazight","اللغة الأمازيغية"),Map.entry("it","الإعلام الآلي"),Map.entry("tech","التكنولوجيا"),
        Map.entry("sport","التربية البدنية والرياضية"),Map.entry("art","التربية التشكيلية"),Map.entry("music","التربية الموسيقية"),
        Map.entry("management","التسيير المحاسبي والمالي"),Map.entry("accounting","التسيير المحاسبي والمالي"),
        Map.entry("economics","الاقتصاد والمناجمنت"),Map.entry("economy","الاقتصاد والمناجمنت"),
        Map.entry("law","القانون"),Map.entry("philosophy","الفلسفة"),Map.entry("philo","الفلسفة"),
        Map.entry("account","التسيير المحاسبي والمالي"),Map.entry("eco","الاقتصاد والمناجمنت"),Map.entry("nat","علوم الطبيعة والحياة"),Map.entry("phys","العلوم الفيزيائية"),Map.entry("hist","التاريخ والجغرافيا"),Map.entry("tam","اللغة الأمازيغية"),Map.entry("project","المشاريع"),Map.entry("read","المطالعة"),Map.entry("lang3","اللغة الأجنبية الثالثة"),Map.entry("spanish","اللغة الإسبانية"),Map.entry("german","اللغة الألمانية"),
        Map.entry("es","اللغة الإسبانية"),Map.entry("de","اللغة الألمانية"));
    private static String val(JsonNode n,String key){JsonNode v=n.path(key);return v.isMissingNode()||v.isNull()?"":v.asText("");}
    private static String first(String... values){for(String v:values)if(v!=null&&!v.isBlank()&&!"null".equals(v))return v;return "";}
    private static String tr(boolean ar,String fr,String arabic){return ar?arabic:fr;}
    private static String formatSubject(String name,String official,boolean ar){
        if(!ar)return name;
        if(!official.isBlank()&&official.codePoints().anyMatch(c->Character.UnicodeScript.of(c)==Character.UnicodeScript.ARABIC))return official;
        if(name.codePoints().anyMatch(c->Character.UnicodeScript.of(c)==Character.UnicodeScript.ARABIC))return name;
        String normalized=BulletinRules.norm(name);
        if(normalized.equals("gestion"))return "التسيير";
        if(normalized.contains("genie civil"))return "الهندسة المدنية";
        if(normalized.contains("genie mecanique"))return "الهندسة الميكانيكية";
        if(normalized.contains("genie electrique"))return "الهندسة الكهربائية";
        if(normalized.contains("genie des procedes"))return "هندسة الطرائق";
        if(normalized.equals("svt")||normalized.contains("sciences de la nature"))return "علوم الطبيعة والحياة";
        if(normalized.contains("activites parascolaires")||normalized.contains("activites extrascolaires"))return "نشاطات لا صفية";
        if(normalized.contains("espagnol"))return "اللغة الإسبانية";
        if(normalized.contains("allemand"))return "اللغة الألمانية";
        if(normalized.contains("italien"))return "اللغة الإيطالية";
        String subject=BulletinRules.subject(name);
        return SUBJECT_AR.getOrDefault(subject,name);
    }
    private static String type(String t,boolean ar){
        if(!ar)return t;
        return switch(t.toLowerCase(Locale.ROOT)){case "évaluation","evaluation"->"تقييم";case "devoir"->"فرض";case "examen"->"اختبار";case "contrôle continu"->"التقويم المستمر";default->t;};
    }
    private static String label(JsonNode a,boolean ar){
        String code=val(a,"criterion");
        return ar?first(val(a,"labelAr"),AR.get(code),val(a,"label"),code):first(val(a,"labelFr"),FR.get(code),val(a,"label"),code);
    }
    private static String response(JsonNode a,boolean ar){
        String option=ar?first(val(a,"optionAr"),val(a,"option"),val(a,"optionFr")):first(val(a,"optionFr"),val(a,"option"),val(a,"optionAr"));
        String free=val(a,"freeText");
        return option.isBlank()?free:free.isBlank()?option:option+" — "+free;
    }
    private record Row(String label,String value){}
    private record Cell(String value,float width,boolean bold){}
    private record Wrapped(List<String> lines,float width,boolean bold){}
    private static String clean(String s){return s==null?"":s.replace("\r\n","\n").replace('\r','\n').replace('\t',' ').replaceAll("[\\p{Cntrl}&&[^\\n]]","");}
    private static final class Painter implements AutoCloseable{
        final PDDocument doc=new PDDocument();final PDFont regular,bold;final boolean ar;
        final String student,clazz,term;PDPage page;PDPageContentStream cs;float y;PDImageXObject logo;
        final Set<Integer> gradePages=new HashSet<>();float pageRoom;
        Painter(boolean ar,String student,String clazz,String term)throws IOException{
            this.ar=ar;this.student=student;this.clazz=clazz;this.term=term;
            regular=load("/fonts/DejaVuSans.ttf");bold=load("/fonts/DejaVuSans-Bold.ttf");
            try(InputStream in=TermReportPdf.class.getResourceAsStream("/sls-logo.png")){
                if(in!=null){BufferedImage img=ImageIO.read(in);if(img!=null)logo=LosslessFactory.createFromImage(doc,img);}
            }
            newPage();
        }
        PDFont load(String name)throws IOException{try(InputStream in=TermReportPdf.class.getResourceAsStream(name)){if(in==null)throw new IOException("Police PDF introuvable : "+name);return PDType0Font.load(doc,in);}}
        PDFont font(boolean b){return b?bold:regular;}
        String display(String value,boolean b)throws IOException{
            String v=ArabicPdfText.visual(clean(value).replace('\n',' '),ar);
            PDFont f=font(b);
            try{f.getStringWidth(v);return v;}catch(IllegalArgumentException ex){
                StringBuilder safe=new StringBuilder();for(int cp:v.codePoints().toArray()){
                    String c=Character.toString(cp);try{f.getStringWidth(c);safe.append(c);}catch(IllegalArgumentException unsupported){safe.append("□");}
                }return safe.toString();
            }
        }
        float width(String s,float size,boolean b)throws IOException{return font(b).getStringWidth(display(s,b))*size/1000f;}
        List<String> wrap(String value,float available,float size,boolean b)throws IOException{
            List<String> out=new ArrayList<>();String source=clean(value);
            for(String paragraph:source.split("\\n",-1)){
                if(paragraph.isBlank()){out.add("");continue;}
                String line="";
                for(String word:paragraph.strip().split("\\s+")){
                    String candidate=line.isEmpty()?word:line+" "+word;
                    if(width(candidate,size,b)<=available){line=candidate;continue;}
                    if(!line.isEmpty()){out.add(line);line="";}
                    for(int cp:word.codePoints().toArray()){
                        String next=line+Character.toString(cp);
                        if(!line.isEmpty()&&width(next,size,b)>available){out.add(line);line="";}
                        line+=Character.toString(cp);
                    }
                }
                if(!line.isEmpty())out.add(line);
            }
            return out.isEmpty()?List.of(""):out;
        }
        void rect(float x,float top,float w,float h,Color c)throws IOException{cs.setNonStrokingColor(c);cs.addRect(x,top-h,w,h);cs.fill();}
        void border(float x,float top,float w,float h)throws IOException{cs.setStrokingColor(BORDER);cs.setLineWidth(.45f);cs.addRect(x,top-h,w,h);cs.stroke();}
        void text(String logical,float x,float baseline,float size,boolean b,Color color)throws IOException{
            logical=clean(logical).replace('\n',' ');if(logical.isEmpty())return;
            String rendered=display(logical,b);
            // Preserve logical Unicode for copy/paste, screen readers and search.
            boolean marked=!logical.equals(rendered);
            if(marked){
                COSDictionary dict=new COSDictionary();dict.setItem(COSName.getPDFName("ActualText"),new COSString(logical));
                cs.beginMarkedContent(COSName.getPDFName("Span"),PDPropertyList.create(dict));
            }
            cs.beginText();cs.setFont(font(b),size);cs.setNonStrokingColor(color);cs.newLineAtOffset(x,baseline);cs.showText(rendered);cs.endText();
            if(marked)cs.endMarkedContent();
        }
        void aligned(String s,float x,float baseline,float w,float size,boolean b,Color c)throws IOException{
            text(s,ar?x+w-width(s,size,b):x,baseline,size,b,c);
        }
        void centered(String s,float x,float baseline,float w,float size,boolean b,Color c)throws IOException{text(s,x+(w-width(s,size,b))/2,baseline,size,b,c);}
        void newPage()throws IOException{
            if(cs!=null)cs.close();page=new PDPage(PDRectangle.A4);doc.addPage(page);cs=new PDPageContentStream(doc,page);
            float top=H-22;
            float offset=logo==null?7:42;
            if(logo!=null)cs.drawImage(logo,ar?W-M-34:M,top-34,34,34);
            rect(ar?W-M-offset:M+offset,top,3,33,BLUE);
            float tx=ar?M:M+offset+9,tw=WIDTH-offset-9;
            aligned(tr(ar,"GROUPE SCOLAIRE PRIVÉ","المجمع المدرسي الخاص"),tx,top-12,tw,12.5f,true,NAVY);
            aligned(tr(ar,"SCIENCES ET LETTRES","علوم وآداب"),tx,top-28,tw,12.5f,true,NAVY);
            rect(M,top-40,WIDTH,1.3f,NAVY);
            centered(tr(ar,"Bilan d’évaluation trimestrielle","حصيلة التقييم الفصلي"),M,top-66,WIDTH,21,true,NAVY);
            String ident=tr(ar,"Élève : ","التلميذ: ")+student+"  |  "+tr(ar,"Classe : ","القسم: ")+clazz+"  |  "+tr(ar,"Trimestre : ","الفصل: ")+term;
            List<String> lines=wrap(ident,WIDTH-18,11,true);
            float ht=lines.size()*14+11,headerTop=top-76;
            rect(M,headerTop,WIDTH,ht,HEADER);
            for(int i=0;i<lines.size();i++)centered(lines.get(i),M+7,headerTop-15-i*14,WIDTH-14,11,true,NAVY);
            y=headerTop-ht-14;pageRoom=room();
        }
        float room(){return y-BOTTOM;}
        void ensure(float h)throws IOException{if(room()<h)newPage();}
        List<Wrapped> prepare(List<Cell> cells)throws IOException{
            List<Wrapped> result=new ArrayList<>();for(Cell c:cells)result.add(new Wrapped(wrap(c.value(),c.width()-2*PAD,SIZE,c.bold()),c.width(),c.bold()));return result;
        }
        int count(List<Wrapped> w){return w.stream().mapToInt(a->a.lines().size()).max().orElse(1);}
        float height(List<Cell> cells)throws IOException{return count(prepare(cells))*LEADING+2*PAD;}
        void chunk(List<Wrapped> cells,float x,int start,int take,Color bg,Color ink)throws IOException{
            float h=take*LEADING+2*PAD;
            float full=0;for(Wrapped c:cells)full+=c.width();
            float cursor=ar?x+full:x;
            for(Wrapped c:cells){
                float xx=ar?cursor-c.width():cursor;
                rect(xx,y,c.width(),h,bg);border(xx,y,c.width(),h);
                for(int j=0;j<take&&start+j<c.lines().size();j++)aligned(c.lines().get(start+j),xx+PAD,y-PAD-SIZE-j*LEADING,c.width()-2*PAD,SIZE,c.bold(),ink);
                cursor+=ar?-c.width():c.width();
            }
        }
        void title(String name)throws IOException{
            List<String> lines=wrap(name,WIDTH-18,14,true);
            // Subject names are schema-limited; render all lines without shrinking.
            float h=lines.size()*17+8;ensure(h+25);rect(M,y,WIDTH,h,BLUE);
            for(int i=0;i<lines.size();i++)aligned(lines.get(i),M+9,y-18-i*17,WIDTH-18,14,true,Color.WHITE);
            y-=h+5;
        }
        float half(){return (WIDTH-10)/2;}
        List<Cell> pair(Row r){float hw=half(),label=hw*.59f;return List.of(new Cell(r.label(),label,false),new Cell(first(r.value(),"—"),hw-label,false));}
        List<Cell> pairHead(){float hw=half(),l=hw*.59f;return List.of(new Cell(tr(ar,"Critère","المعيار"),l,true),new Cell(tr(ar,"Appréciation","التقييم"),hw-l,true));}
        List<Cell> comment(Row r){float l=WIDTH*.34f;return List.of(new Cell(r.label(),l,true),new Cell(first(r.value(),"—"),WIDTH-l,false));}
        void miniHeaders()throws IOException{
            float hw=half(),left=ar?M+hw+10:M,right=ar?M:M+hw+10;
            String a=tr(ar,"Comportement et participation","السلوك والمشاركة"),b=tr(ar,"Travail et apprentissage","العمل والتعلم");
            float h=22;
            for(int i=0;i<2;i++){float x=i==0?left:right;rect(x,y,hw,h,PALE_BLUE);border(x,y,hw,h);centered(i==0?a:b,x,y-15,hw,10.6f,true,NAVY);}
            y-=h;
            List<Wrapped> wh=prepare(pairHead());int n=count(wh);
            chunk(wh,left,0,n,HEADER,NAVY);chunk(wh,right,0,n,HEADER,NAVY);y-=n*LEADING+2*PAD;
        }
        void panel(String subject,List<Row> a,List<Row> b,List<Row> comments)throws IOException{
            float desired=wrap(subject,WIDTH-18,14,true).size()*17+8+5+height(pairHead())+22+7+13;
            for(int i=0;i<a.size();i++)desired+=Math.max(height(pair(a.get(i))),height(pair(b.get(i))));
            for(Row r:comments)desired+=height(comment(r));
            // Keep normal subject cards together, but permit arbitrarily long comments to continue.
            if(desired<=pageRoom && room()<desired)newPage();
            ensure(90);int panelPage=doc.getNumberOfPages();float panelTop=y;title(subject);miniHeaders();
            float hw=half(),left=ar?M+hw+10:M,right=ar?M:M+hw+10;
            for(int i=0;i<a.size();i++){
                List<Wrapped> wa=prepare(pair(a.get(i))),wb=prepare(pair(b.get(i)));
                int n=Math.max(count(wa),count(wb)),start=0;
                while(start<n){
                    if(room()<LEADING+2*PAD){newPage();title(subject+tr(ar," — suite"," — تابع"));miniHeaders();}
                    int take=Math.min(n-start,Math.max(1,(int)((room()-2*PAD)/LEADING)));
                    Color bg=i%2==0?Color.WHITE:LIGHT;
                    chunk(wa,left,start,take,bg,TEXT);chunk(wb,right,start,take,bg,TEXT);y-=take*LEADING+2*PAD;start+=take;
                }
            }
            y-=7;
            for(int i=0;i<comments.size();i++){
                List<Wrapped> w=prepare(comment(comments.get(i)));int n=count(w),start=0;
                while(start<n){
                    if(room()<LEADING+2*PAD){newPage();title(subject+tr(ar," — suite"," — تابع"));}
                    int take=Math.min(n-start,Math.max(1,(int)((room()-2*PAD)/LEADING)));
                    chunk(w,M,start,take,i%2==0?LIGHT:Color.WHITE,TEXT);y-=take*LEADING+2*PAD;start+=take;
                }
            }
            if(doc.getNumberOfPages()==panelPage)border(M,panelTop,WIDTH,panelTop-y+4);
            y-=13;
        }
        List<Cell> gradeCells(String a,String b,String c,String d,boolean header){
            return List.of(new Cell(a,WIDTH*.26f,header),new Cell(b,WIDTH*.39f,header),new Cell(c,WIDTH*.19f,header),new Cell(d,WIDTH*.16f,header));
        }
        void gradeHeader()throws IOException{
            title(tr(ar,"Notes et évaluations","العلامات والتقييمات"));
            gradePages.add(doc.getNumberOfPages());
            List<Wrapped> w=prepare(gradeCells(tr(ar,"Matière","المادة"),tr(ar,"Évaluation / type","التقييم / النوع"),tr(ar,"Date","التاريخ"),tr(ar,"Note","العلامة"),true));
            chunk(w,M,0,count(w),HEADER,NAVY);y-=count(w)*LEADING+2*PAD;
        }
        void grades(JsonNode root)throws IOException{
            Map<String,String> officialSubjects=new HashMap<>();
            for(JsonNode e:root.path("evaluations"))if(!val(e,"subjectNameAr").isBlank())officialSubjects.putIfAbsent(val(e,"subjectName"),val(e,"subjectNameAr"));
            ensure(80);gradeHeader();int index=0;
            for(JsonNode g:root.path("grades")){
                String title=val(g,"title"),type=type(val(g,"type"),ar);
                String date=val(g,"assessmentDate");if(date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))date=date.substring(8)+"/"+date.substring(5,7)+"/"+date.substring(0,4);
                String score=val(g,"score")+" / "+val(g,"maxScore");
                List<Wrapped> w=prepare(gradeCells(formatSubject(val(g,"subjectName"),first(val(g,"subjectNameAr"),officialSubjects.get(val(g,"subjectName"))),ar),title+(type.isBlank()?"":" / "+type),date,score,false));
                int n=count(w),start=0;
                while(start<n){
                    if(room()<LEADING+2*PAD){newPage();gradeHeader();}
                    int take=Math.min(n-start,Math.max(1,(int)((room()-2*PAD)/LEADING)));
                    chunk(w,M,start,take,index%2==0?Color.WHITE:LIGHT,TEXT);y-=take*LEADING+2*PAD;start+=take;
                }index++;
            }
            if(index==0){ensure(25);aligned(tr(ar,"Aucune note publiée.","لا توجد علامات منشورة."),M,y-12,WIDTH,SIZE,false,TEXT);y-=20;}
        }
        byte[] bytes()throws IOException{
            cs.close();cs=null;int total=doc.getNumberOfPages();
            for(int i=0;i<total;i++){
                cs=new PDPageContentStream(doc,doc.getPage(i),PDPageContentStream.AppendMode.APPEND,true,true);
                rect(M,33,WIDTH,1,NAVY);
                String label=gradePages.contains(i+1)?tr(ar,"Sciences et Lettres — Notes et évaluations","علوم وآداب — العلامات والتقييمات"):tr(ar,"Notes et évaluations : voir à la fin du rapport","العلامات والتقييمات: في نهاية التقرير");
                aligned(label,ar?M+48:M,18,WIDTH-48,8.5f,true,NAVY);
                String page=(i+1)+" / "+total;text(page,ar?M:W-M-width(page,9,true),18,9,true,NAVY);
                cs.close();cs=null;
            }
            ByteArrayOutputStream out=new ByteArrayOutputStream();doc.save(out);return out.toByteArray();
        }
        @Override public void close()throws IOException{try{if(cs!=null)cs.close();}finally{doc.close();}}
    }
    public static byte[] render(String snapshot)throws IOException{return render(snapshot,"");}
    public static byte[] render(String snapshot,String publishedAt)throws IOException{return render(snapshot,publishedAt,"fr","","");}
    public static byte[] render(String snapshot,String publishedAt,String lang,String officialName,String trimester)throws IOException{
        JsonNode root=JSON.readTree(snapshot);boolean ar="ar".equals(lang);
        String student=val(root,"studentName"),clazz=val(root,"className");
        if(student.isBlank()||clazz.isBlank())throw new IOException("Snapshot incomplet : élève ou classe absent.");
        if(ar)student=first(val(root,"studentNameAr"),officialName,student);
        String term=first(val(root,"trimester"),trimester,"—");
        if(ar)term=switch(term){case "1"->"الأول";case "2"->"الثاني";case "3"->"الثالث";default->term;};
        try(Painter p=new Painter(ar,student,clazz,term)){
            for(JsonNode ev:root.path("evaluations")){
                String subject=formatSubject(val(ev,"subjectName"),val(ev,"subjectNameAr"),ar);
                if(subject.isBlank())throw new IOException("Matière absente du snapshot");
                Map<String,Row> criteria=new LinkedHashMap<>();List<Row> other=new ArrayList<>();
                for(JsonNode ans:ev.path("answers")){
                    String code=val(ans,"criterion");Row r=new Row(label(ans,ar),response(ans,ar));
                    if(criteria.putIfAbsent(code,r)!=null)other.add(r);
                }
                List<Row> a=new ArrayList<>(),b=new ArrayList<>(),comments=new ArrayList<>();
                for(String[] codes:new String[][]{BEHAVIOR,WORK})for(String code:codes){
                    Row r=criteria.remove(code);if(r==null)r=new Row((ar?AR:FR).get(code),"—");
                    // Always use the compact label of the approved mockup for the twelve standard criteria.
                    r=new Row((ar?AR:FR).get(code),r.value());(codes==BEHAVIOR?a:b).add(r);
                }
                for(String code:List.of("DIFFICULTY","RECOMMENDATION")){
                    Row r=criteria.remove(code);comments.add(r==null?new Row((ar?AR:FR).get(code),"—"):r);
                }
                comments.addAll(criteria.values());comments.addAll(other);
                String advice=val(ev,"recommendations");
                comments.add(new Row(tr(ar,"Conseils pour progresser","نصائح للتقدم"),first(advice,"—")));
                for(Row r:List.of(new Row(tr(ar,"Difficultés (complément)","صعوبات إضافية"),val(ev,"difficulties")),new Row(tr(ar,"Observations de l’enseignant","ملاحظات الأستاذ"),val(ev,"observation"))))
                    if(!r.value().isBlank())comments.add(r);
                p.panel(subject,a,b,comments);
            }
            p.grades(root);return p.bytes();
        }catch(IllegalArgumentException ex){throw new IOException("Erreur de génération du rapport PDF",ex);}
    }
}
