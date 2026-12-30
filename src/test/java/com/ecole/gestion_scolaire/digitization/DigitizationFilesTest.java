package com.ecole.gestion_scolaire.digitization;

import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;

class DigitizationFilesTest {
    private static final String HEADER="اللقب\tالاسم\tالقسم\tالشعبة\n";
    private static final String CLASS="ثانية ثانوي تسيير واقتصاد 1";
    @Test void importsUnicodeRosterWithoutInventingAnIdentifier(){
        var parsed=DigitizationFiles.parse("roster.txt",("\uFEFF"+HEADER+"بن علي\tمحمد\t"+CLASS+"\tتسيير واقتصاد\n").getBytes(StandardCharsets.UTF_8));
        assertEquals(1,parsed.groups().size());assertEquals(1,parsed.pupils().size());
        assertNull(parsed.pupils().get(0).number());assertNull(parsed.startYear());assertEquals("محمد",parsed.pupils().get(0).firstName());
    }
    @Test void rejectsAmbiguousHomonymsInIdentifierLessRoster(){
        String row="بن علي\tمحمد\t"+CLASS+"\tتسيير واقتصاد\n";
        assertThrows(IllegalArgumentException.class,()->DigitizationFiles.parse("roster.txt",(HEADER+row+row).getBytes(StandardCharsets.UTF_8)));
    }
    @Test void importsFrenchHeaderWithArabicNamesAndLeadingZeroMatricule(){
        String header="Matricule\tNom\tPrénom\tClasse\tFilière\n";
        String row="0012345678901234\tبن علي\tمحمد\t"+CLASS+"\tGestion et économie\n";
        var parsed=DigitizationFiles.parse("roster.txt",(header+row).getBytes(StandardCharsets.UTF_8));
        assertEquals(1,parsed.pupils().size());assertEquals("0012345678901234",parsed.pupils().get(0).number());
        assertEquals("محمد",parsed.pupils().get(0).firstName());assertNull(parsed.pupils().get(0).birthDate());
        assertEquals(DigitizationFiles.streamKey("تسيير واقتصاد"),DigitizationFiles.streamKey("Gestion et économie"));
    }
    @Test void distinctNumbersDistinguishHomonymsButDuplicateNumberIsRejected(){
        String header="Matricule\tNom\tPrénom\tClasse\tFilière\n";
        String row="\tبن علي\tمحمد\t"+CLASS+"\tGestion et économie\n";
        var parsed=DigitizationFiles.parse("roster.txt",(header+"0123"+row+"0124"+row).getBytes(StandardCharsets.UTF_8));
        assertEquals(2,parsed.pupils().size());
        assertThrows(IllegalArgumentException.class,()->DigitizationFiles.parse("roster.txt",(header+"0123"+row+"0123"+row).getBytes(StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class,()->DigitizationFiles.parse("roster.txt",(header+"1.234E15"+row).getBytes(StandardCharsets.UTF_8)));
    }
    @Test void preservesLongTextIdentifierAndDeduplicatesAcrossSubjects()throws Exception{
        var parsed=DigitizationFiles.parse("example.xlsx",workbook("inlineStr","0012345678901234"));
        assertEquals(1,parsed.pupils().size());assertEquals(2,parsed.sheets().size());
        assertEquals("0012345678901234",parsed.pupils().get(0).number());
        assertEquals(LocalDate.of(2010,5,20),parsed.pupils().get(0).birthDate());
        assertEquals(Integer.valueOf(2026),parsed.startYear());
    }
    @Test void rejectsLongNumericIdentifiersThatExcelCanRound()throws Exception{
        byte[] file=workbook("n","1234567890123456");
        assertThrows(IllegalArgumentException.class,()->DigitizationFiles.parse("unsafe.xlsx",file));
    }
    @Test void acceptsRelativeAbsoluteAndDotWorksheetUris()throws Exception{
        for(String target:new String[]{"worksheets/sheet1.xml","/xl/worksheets/sheet1.xml","./worksheets/sheet1.xml"}){
            var parsed=DigitizationFiles.parse("example.xlsx",workbook("inlineStr","0012345678901234",target));
            assertEquals(1,parsed.pupils().size());assertEquals(2,parsed.sheets().size());
            assertEquals("0012345678901234",parsed.pupils().get(0).number());
        }
    }
    @Test void rejectsExternalAndEscapingWorksheetUris()throws Exception{
        for(String target:new String[]{"https://example.test/sheet1.xml","//example.test/sheet.xml",
                "../worksheets/sheet1.xml","/xl/worksheets/../../outside.xml",
                "worksheets/sheet1.xml?x=1","worksheets/sheet1.xml#x","worksheets\\sheet1.xml"}){
            byte[] file=workbook("inlineStr","0012345678901234",target);
            var failure=assertThrows(IllegalArgumentException.class,()->DigitizationFiles.parse("unsafe.xlsx",file));
            assertEquals("Chemin de feuille Excel inattendu.",failure.getMessage());
        }
    }
    @Test void refusesUnknownFormatAndOversize(){
        assertThrows(IllegalArgumentException.class,()->DigitizationFiles.parse("x.xls",new byte[]{1}));
        assertThrows(IllegalArgumentException.class,()->DigitizationFiles.parse("x.xlsx",new byte[DigitizationFiles.MAX_FILE+1]));
    }
    @Test void suggestionsAreNotAnAutomaticMatch(){
        assertTrue(DigitizationMatching.score("بن علي","محمد","BENALI","MOHAMED",true,false)>0);
        assertEquals(0,DigitizationMatching.score("بن علي","محمد","BENALI","MOHAMED",false,true));
    }
    private static byte[] workbook(String type,String number)throws IOException{
        return workbook(type,number,"worksheets/sheet1.xml");
    }
    private static byte[] workbook(String type,String number,String target)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(bytes)){
            part(zip,"xl/workbook.xml","""
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                 xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                 <sheets><sheet name="Math" sheetId="1" r:id="rId1"/><sheet name="Projet" sheetId="2" r:id="rId2"/></sheets>
                </workbook>
                """);
            part(zip,"xl/_rels/workbook.xml.rels","""
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="%s"/>
                <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
                </Relationships>
                """.formatted(target));
            for(int i=1;i<=2;i++){
                String numberCell=type.equals("n")?"<c r=\"A9\"><v>"+number+"</v></c>":cell("A9",number);
                part(zip,"xl/worksheets/sheet"+i+".xml","""
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>
                    """+"<row r=\"5\">"+cell("A5","وثيقة حجز النقاط الخاصة بـ:الفصل الأول السنة الدراسية : 2026-2027 الفوج التربوي : "+CLASS+" مادة : "+(i==1?"رياضيات":"تثمين المشاريع"))+"</row>"
                    +"<row r=\"6\">"+cell("A6","3224001")+cell("B6","20261")+cell("C6",i==1?"03":"17")+"</row>"
                    +"<row r=\"7\">"+cell("A7","matricule")+cell("B7","nom")+cell("C7","prenom")+cell("D7","date_n")+"</row>"
                    +"<row r=\"8\">"+cell("A8","رقم التسجيل")+"</row>"
                    +"<row r=\"9\">"+numberCell+cell("B9","بن علي")+cell("C9","محمد")+cell("D9","20-05-2010")+"</row></sheetData></worksheet>");
            }
        }
        return bytes.toByteArray();
    }
    private static String cell(String address,String value){
        return "<c r=\""+address+"\" t=\"inlineStr\"><is><t>"+value+"</t></is></c>";
    }
    private static void part(ZipOutputStream zip,String path,String text)throws IOException{
        zip.putNextEntry(new ZipEntry(path));zip.write(text.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
    }
}
