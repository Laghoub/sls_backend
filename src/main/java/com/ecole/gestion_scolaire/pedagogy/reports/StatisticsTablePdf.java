package com.ecole.gestion_scolaire.pedagogy.reports;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.*;
import org.springframework.http.*;
import java.io.*;
import java.util.*;

public final class StatisticsTablePdf {
 private StatisticsTablePdf(){}
 private static String safe(PDFont f,Object value){
  StringBuilder b=new StringBuilder();
  Objects.toString(value,"—").codePoints().forEach(cp->{String s=new String(Character.toChars(cp));try{f.encode(s);b.append(s);}catch(IOException|IllegalArgumentException ex){b.append('?');}});return b.toString();
 }
 private static void text(PDPageContentStream c,PDFont f,float size,float x,float y,String s)throws IOException{c.beginText();c.setFont(f,size);c.newLineAtOffset(x,y);c.showText(safe(f,s));c.endText();}
 private static List<String> wrap(PDFont f,Object value,float width)throws IOException{
  String s=safe(f,value);List<String> lines=new ArrayList<>();StringBuilder line=new StringBuilder();
  for(String word:s.split("\\s+")){String candidate=line.length()==0?word:line+" "+word;if(f.getStringWidth(candidate)*9/1000<=width){line.setLength(0);line.append(candidate);}else{if(line.length()>0)lines.add(line.toString());line.setLength(0);for(char ch:word.toCharArray()){if(f.getStringWidth(line.toString()+ch)*9/1000>width){lines.add(line.toString());line.setLength(0);}line.append(ch);}}}if(line.length()>0||lines.isEmpty())lines.add(line.toString());return lines;
 }
 public static String value(Map<String,Object> r,String key){return Objects.toString(r.get(key),"—");}
 public static List<String> row(Map<String,Object> r,String... keys){return Arrays.stream(keys).map(k->value(r,k)).toList();}
 public static ResponseEntity<byte[]> response(String filename,String title,String subtitle,String summary,String[] headers,float[] widths,List<List<String>> rows)throws IOException{
  try(PDDocument doc=new PDDocument();ByteArrayOutputStream out=new ByteArrayOutputStream()){
   PDFont normal=new PDType1Font(Standard14Fonts.FontName.HELVETICA),bold=new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
   List<List<String>> data=rows.isEmpty()?List.of(Collections.nCopies(headers.length,"—")):rows;
   int index=0,offset=0;
   while(index<data.size()){
    PDPage page=new PDPage(new PDRectangle(PDRectangle.A4.getHeight(),PDRectangle.A4.getWidth()));doc.addPage(page);
    try(PDPageContentStream c=new PDPageContentStream(doc,page)){
     c.setNonStrokingColor(24f / 255f, 49f / 255f, 78f / 255f);text(c,bold,15,32,560,"GROUPE SCOLAIRE PRIVÉ SCIENCES ET LETTRES");text(c,bold,13,32,538,title);
     float y=520;for(String line:wrap(normal,subtitle,770)){text(c,normal,9,32,y,line);y-=12;}for(String line:wrap(normal,summary+" | Lignes : "+rows.size(),770)){text(c,normal,9,32,y,line);y-=12;}
     y-=8;c.setNonStrokingColor(24f / 255f, 49f / 255f, 78f / 255f);c.addRect(32,y-23,778,23);c.fill();c.setNonStrokingColor(255f / 255f, 255f / 255f, 255f / 255f);float x=32;for(int j=0;j<headers.length;j++){text(c,bold,9,x+5,y-15,headers[j]);x+=widths[j];}y-=23;
     while(index<data.size()){
      List<List<String>> cells=new ArrayList<>();int max=1;for(int j=0;j<headers.length;j++){var lines=wrap(normal,data.get(index).get(j),widths[j]-10);cells.add(lines);max=Math.max(max,lines.size());}
      int count=Math.min(max-offset,(int)((y-48-8)/12));if(count<=0)break;float h=count*12+8;
      if(index%2==0){c.setNonStrokingColor(239f / 255f, 244f / 255f, 249f / 255f);c.addRect(32,y-h,778,h);c.fill();}c.setNonStrokingColor(25f / 255f, 35f / 255f, 48f / 255f);x=32;
      for(int j=0;j<headers.length;j++){var lines=cells.get(j);for(int k=0;k<count&&offset+k<lines.size();k++)text(c,normal,9,x+5,y-14-k*12,lines.get(offset+k));x+=widths[j];}
      y-=h;offset+=count;if(offset>=max){index++;offset=0;}else break;
     }
     text(c,normal,9,32,28,"Page "+doc.getNumberOfPages());
    }
   }
   doc.save(out);return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+filename+"\"").cacheControl(CacheControl.noStore()).body(out.toByteArray());
  }
 }
}
