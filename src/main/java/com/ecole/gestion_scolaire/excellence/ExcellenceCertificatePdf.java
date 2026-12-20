package com.ecole.gestion_scolaire.excellence;

import java.awt.*;
import java.awt.font.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.text.AttributedString;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;

/** Self-contained bilingual certificate, rasterized with Java text shaping for Arabic. */
final class ExcellenceCertificatePdf {
    private static final Color NAVY=new Color(24,49,78),GOLD=new Color(177,145,72);
    private ExcellenceCertificatePdf() {}
    static byte[] create(String name,String detail,String cycle,String kind,int term,String schoolYear,boolean ar,int position) throws IOException {
        BufferedImage page=new BufferedImage(1684,1190,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=page.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Font font;
            try(InputStream in=ExcellenceCertificatePdf.class.getResourceAsStream("/excellence/DejaVuSans.ttf")) {
                if(in==null)throw new IOException("Certificate font missing");
                font=Font.createFont(Font.TRUETYPE_FONT,in);
            } catch(FontFormatException ex){throw new IOException("Certificate font invalid",ex);}
            g.setColor(Color.WHITE);g.fillRect(0,0,page.getWidth(),page.getHeight());
            g.setColor(NAVY);g.setStroke(new BasicStroke(12));g.drawRect(35,35,1614,1120);
            g.setColor(GOLD);g.setStroke(new BasicStroke(3));g.drawRect(57,57,1570,1076);
            try(InputStream in=ExcellenceCertificatePdf.class.getResourceAsStream("/sls-logo.png")) {
                if(in!=null){BufferedImage logo=ImageIO.read(in);if(logo!=null){
                    double scale=Math.min(210.0/logo.getWidth(),150.0/logo.getHeight());
                    int w=(int)(logo.getWidth()*scale),h=(int)(logo.getHeight()*scale);
                    g.drawImage(logo,(1684-w)/2,85,w,h,null);
                }}
            }
            center(g,font,ar?"المجمع المدرسي الخاص علوم وآداب":"Groupe scolaire privé Sciences et Lettres",36,280,NAVY,true);
            center(g,font,ar?"وسام التميز":"Les distinctions de l’excellence",60,390,GOLD,true);
            center(g,font,ar?"شهادة تقدير":"Diplôme d’honneur",40,462,NAVY,true);
            center(g,font,ar?"يمنح هذا الوسام إلى":"Cette distinction est décernée à",30,560,NAVY,false);
            center(g,font,name,68,677,NAVY,true);
            String honor=ar?("TEACHER".equals(kind)?"الأستاذ المتميز":"التلميذ المتميز"):("TEACHER".equals(kind)?"Enseignant distingué":"Élève distingué");
            String cycleName=switch(cycle){case "PR"->ar?"الابتدائي":"Primaire";case "CO"->ar?"المتوسط":"Collège";case "LY"->ar?"الثانوي":"Lycée";default->ar?"جميع الأطوار":"Tous cycles";};
            String place=ar?switch(position){case 1->"المرتبة الأولى";case 2->"المرتبة الثانية";default->"المرتبة الثالثة";}:
                switch(position){case 1->"1re place";case 2->"2e place";default->"3e place";};
            center(g,font,honor+" — "+cycleName,38,745,NAVY,true);
            center(g,font,place,34,795,GOLD,true);
            if(!detail.isBlank())center(g,font,detail,32,835,NAVY,false);
            center(g,font,(ar?"الفصل ":"Trimestre ")+term+"  •  "+schoolYear,32,910,NAVY,false);
            g.setColor(GOLD);g.drawLine(1130,1025,1480,1025);
            centerAt(g,font,ar?"الإدارة":"La direction",28,1070,1305,NAVY,false);
        } finally { g.dispose(); }
        try(PDDocument doc=new PDDocument();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            PDPage pdfPage=new PDPage(new PDRectangle(PDRectangle.A4.getHeight(),PDRectangle.A4.getWidth()));doc.addPage(pdfPage);
            try(PDPageContentStream stream=new PDPageContentStream(doc,pdfPage)){
                stream.drawImage(LosslessFactory.createFromImage(doc,page),0,0,pdfPage.getMediaBox().getWidth(),pdfPage.getMediaBox().getHeight());
            }
            doc.save(out);return out.toByteArray();
        }
    }
    private static void center(Graphics2D g,Font font,String text,float size,int y,Color color,boolean bold){
        centerAt(g,font,text,size,y,842,color,bold);
    }
    private static void centerAt(Graphics2D g,Font font,String text,float size,int y,int x,Color color,boolean bold){
        if(text==null||text.isBlank())return;
        TextLayout layout;
        do {
            AttributedString s=new AttributedString(text);
            s.addAttribute(TextAttribute.FONT,font.deriveFont(bold?Font.BOLD:Font.PLAIN,size));
            layout=new TextLayout(s.getIterator(),g.getFontRenderContext());
            if(layout.getAdvance()<=1400||size<=12)break;
            size-=2;
        } while(true);
        g.setColor(color);layout.draw(g,x-layout.getAdvance()/2,y);
    }
}
