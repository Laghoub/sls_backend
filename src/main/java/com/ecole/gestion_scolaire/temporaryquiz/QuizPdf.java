package com.ecole.gestion_scolaire.temporaryquiz;
import java.awt.*;
import java.awt.font.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.text.AttributedString;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.springframework.http.*;
final class QuizPdf {
 static String tr(String lang,String ar,String fr,String en){return switch(lang){case "ar"->ar;case "fr"->fr;default->en;};}
 static String date(Object value){if(value==null)return "";Instant i=value instanceof Instant x?x:value instanceof OffsetDateTime x?x.toInstant():value instanceof java.sql.Timestamp x?x.toInstant():null;return i==null?value.toString():DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss").withZone(TemporaryQuizController.ALGER).format(i);}
 static class Painter implements AutoCloseable {
  final PDDocument doc=new PDDocument(); BufferedImage img;Graphics2D g;int y;final String lang,title;final Font font;
  Painter(String lang,String title)throws IOException{this.lang=lang;this.title=title;String path=System.getProperty("sls.pdf.font","/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf");Font f;try{f=Font.createFont(Font.TRUETYPE_FONT,new File(path));}catch(Exception e){f=new Font("SansSerif",Font.PLAIN,24);}font=f.deriveFont(24f);page();}
  void flush()throws IOException{if(g==null)return;g.dispose();PDPage p=new PDPage(PDRectangle.A4);doc.addPage(p);try(PDPageContentStream c=new PDPageContentStream(doc,p)){c.drawImage(LosslessFactory.createFromImage(doc,img),0,0,p.getMediaBox().getWidth(),p.getMediaBox().getHeight());}g=null;}
  void page()throws IOException{flush();img=new BufferedImage(1190,1684,BufferedImage.TYPE_INT_RGB);g=img.createGraphics();g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);g.setColor(Color.WHITE);g.fillRect(0,0,1190,1684);g.setColor(new Color(24,49,78));try(InputStream in=QuizPdf.class.getResourceAsStream("/sls-logo.png")){if(in!=null){BufferedImage logo=ImageIO.read(in);if(logo!=null)g.drawImage(logo,70,45,100,100*logo.getHeight()/logo.getWidth(),null);}}y=170;line(tr(lang,"المجمع المدرسي الخاص علوم وآداب","Groupe scolaire privé Sciences et Lettres","Sciences et Lettres Private School"),true);line(title,true);g.setColor(new Color(180,150,80));g.fillRect(70,y,1050,3);y+=25;}
  void line(String s,boolean bold)throws IOException{if(s==null||s.isEmpty())return;AttributedString as=new AttributedString(s);as.addAttribute(TextAttribute.FONT,font.deriveFont(bold?Font.BOLD:Font.PLAIN,bold?28f:24f));LineBreakMeasurer m=new LineBreakMeasurer(as.getIterator(),g.getFontRenderContext());while(m.getPosition()<s.length()){TextLayout t=m.nextLayout(1050);if(y>1570)page();g.setColor(new Color(24,49,78));y+=(int)Math.ceil(t.getAscent());t.draw(g,lang.equals("ar")?1120-t.getAdvance():70,y);y+=(int)Math.ceil(t.getDescent()+t.getLeading())+9;}}
  void option(String value,boolean selected,boolean correct)throws IOException{
   boolean rtl=lang.equals("ar"); int x=rtl?1090:80; int top=y+5;
   g.setColor(new Color(24,49,78));g.setStroke(new BasicStroke(2));g.drawRect(x,top,20,20);
   if(selected){g.drawLine(x+3,top+10,x+8,top+16);g.drawLine(x+8,top+16,x+18,top+3);}
   AttributedString as=new AttributedString(value);as.addAttribute(TextAttribute.FONT,font.deriveFont(23f));if(selected)as.addAttribute(TextAttribute.UNDERLINE,TextAttribute.UNDERLINE_ON);
   LineBreakMeasurer m=new LineBreakMeasurer(as.getIterator(),g.getFontRenderContext());
   while(m.getPosition()<value.length()){TextLayout t=m.nextLayout(970);y+=(int)Math.ceil(t.getAscent());g.setColor(correct?new Color(24,110,65):new Color(24,49,78));t.draw(g,rtl?1065-t.getAdvance():115,y);y+=(int)Math.ceil(t.getDescent()+t.getLeading())+8;}
  }
  void score(int score){g.setColor(new Color(250,235,235));g.fillRoundRect(860,y,260,85,18,18);g.setColor(new Color(170,30,40));g.setFont(font.deriveFont(Font.BOLD,44f));String value=score+" / 20";g.drawString(value,990-g.getFontMetrics().stringWidth(value)/2,y+57);y+=105;}
  void tableRow(String[] cells,boolean header)throws IOException{
   int[] widths={230,230,235,235,120}; java.util.List<java.util.List<TextLayout>> layouts=new ArrayList<>();int h=58;
   for(int i=0;i<cells.length;i++){String value=cells[i].isEmpty()?"—":cells[i];AttributedString as=new AttributedString(value);as.addAttribute(TextAttribute.FONT,font.deriveFont(header?Font.BOLD:Font.PLAIN,20f));LineBreakMeasurer m=new LineBreakMeasurer(as.getIterator(),g.getFontRenderContext());java.util.List<TextLayout> ls=new ArrayList<>();while(m.getPosition()<value.length())ls.add(m.nextLayout(widths[i]-20));layouts.add(ls);h=Math.max(h,ls.size()*29+20);}
   if(!header&&y+h>1550){page();tableRow(new String[]{"Nom","Prénom","Date début","Date fin","Note /20"},true);}
   int x=70;for(int i=0;i<cells.length;i++){g.setColor(header?new Color(24,49,78):new Color(247,249,252));g.fillRect(x,y,widths[i],h);g.setColor(new Color(205,213,224));g.drawRect(x,y,widths[i],h);g.setColor(header?Color.WHITE:new Color(24,49,78));int baseline=y+29;for(TextLayout t:layouts.get(i)){t.draw(g,x+10,baseline);baseline+=29;}x+=widths[i];}y+=h;
  }
  byte[] bytes()throws IOException{flush();ByteArrayOutputStream out=new ByteArrayOutputStream();doc.save(out);return out.toByteArray();}
  public void close()throws IOException{if(g!=null)g.dispose();doc.close();}
 }
 static ResponseEntity<byte[]> response(String name,byte[] b){return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+name+"\"").cacheControl(CacheControl.noStore()).body(b);}
 static ResponseEntity<byte[]> copy(TemporaryQuizController.Attempt a)throws IOException{
  String l=a.lang;try(Painter p=new Painter(l,tr(l,"نسخة اختبار الإعلام الآلي","Copie du devoir d'informatique","Computer science assessment"))){
   p.line(a.last+" "+a.first+" — "+a.level,true);p.line(tr(l,"البداية: ","Début : ","Started: ")+date(a.start),false);p.line(tr(l,"النهاية: ","Fin : ","Finished: ")+date(a.end),false);p.score(a.score);
   for(int i=0;i<20;i++){if(p.y>1100)p.page();String[] t=QuizBank.forLevel(a.level).get(a.order[i]).in(l);p.g.setColor(new Color(225,231,239));p.g.fillRect(70,p.y,1050,2);p.y+=15;p.line((i+1)+". "+t[0],true);for(int j:TemporaryQuizController.ints(a.options[i]))p.option(t[j+1]+(j==0?tr(l," (صحيح)"," (correct)"," (correct)"):""),a.answers[i]==j,j==0);p.y+=5;p.line(tr(l,"النقطة: ","Point : ","Point: ")+(a.answers[i]==0?1:0)+" / 1",true);p.y+=20;}
   return response("copie-informatique.pdf",p.bytes());}}
 static ResponseEntity<byte[]> results(java.util.List<Map<String,Object>> rows)throws IOException{try(Painter p=new Painter("fr","Résultats du devoir en ligne")){p.tableRow(new String[]{"Nom","Prénom","Date début","Date fin","Note /20"},true);for(var r:rows)p.tableRow(new String[]{Objects.toString(r.get("lastName"),""),Objects.toString(r.get("firstName"),""),date(r.get("startedAt")),date(r.get("finishedAt")),Objects.toString(r.get("score"),"")+" / 20"},false);return response("notes-devoir.pdf",p.bytes());}}
}
