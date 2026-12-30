package com.ecole.gestion_scolaire.digitization;

import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;

class OfficialGradeFilesTest {
    @Test void parsesZeroBlankAbsenceExemptionAndVariableBarème()throws Exception{
        var wb=DigitizationFiles.parseGrades("grades.xlsx",book(cell("E9","0")+cell("F9","غائب")+cell("G9","معفى")+cell("H9","12,5")+cell("J9","Appréciation test")+cell("K9","Conseil test")));
        assertEquals(1,wb.rows().size());
        var row=wb.rows().get(0);assertEquals("0012345678901234",row.pupil().number());assertEquals(5,row.components().size());
        assertEquals(DigitizationFiles.GradeStatus.GRADED,row.components().get(0).status());
        assertEquals(0,row.components().get(0).score().compareTo(BigDecimal.ZERO));
        assertEquals(DigitizationFiles.GradeStatus.ABSENT,row.components().get(1).status());
        assertEquals(DigitizationFiles.GradeStatus.EXEMPT,row.components().get(2).status());
        assertEquals(0,row.components().get(3).score().compareTo(new BigDecimal("12.5")));
        assertEquals(0,row.components().get(0).maxScore().compareTo(BigDecimal.TEN));
        assertEquals(DigitizationFiles.GradeStatus.MISSING,row.components().get(4).status());
        assertNull(row.components().get(4).score());
        assertEquals("Appréciation test",row.observation());assertEquals("Conseil test",row.advice());
    }
    @Test void rejectsOutOfRangeUnknownFormulaUndeclaredAndEmptyTemplate()throws Exception{
        for(String mark:new String[]{cell("E9","10,1"),cell("E9","?"),"<c r=\"E9\"><f>1+2</f><v>3</v></c>",
                cell("E9","5")+cell("L9","2"),""}){
            byte[] data=book(mark);
            assertThrows(IllegalArgumentException.class,()->DigitizationFiles.parseGrades("grades.xlsx",data));
        }
    }
    @Test void identityImportStillIgnoresMarks()throws Exception{
        byte[] data=book(cell("E9","invalide"));
        assertEquals(1,DigitizationFiles.parse("example.xlsx",data).pupils().size());
        assertThrows(IllegalArgumentException.class,()->DigitizationFiles.parseGrades("example.xlsx",data));
    }
    private static String cell(String ref,String v){return "<c r=\""+ref+"\" t=\"inlineStr\"><is><t>"+v+"</t></is></c>";}
    private static String row(int i,String cells){return "<row r=\""+i+"\">"+cells+"</row>";}
    private static void entry(ZipOutputStream zip,String name,String text)throws IOException{
        zip.putNextEntry(new ZipEntry(name));zip.write(text.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
    }
    private static byte[] book(String marks)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(bytes)){
            entry(zip,"xl/workbook.xml","""
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                <sheets><sheet name="Test" sheetId="1" r:id="rId1"/></sheets></workbook>
                """);
            entry(zip,"xl/_rels/workbook.xml.rels","""
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                 <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                </Relationships>
                """);
            entry(zip,"xl/worksheets/sheet1.xml","<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>"
                +row(5,cell("A5","السنة الدراسية : 2026-2027 الفوج التربوي : ثانية ثانوي تسيير واقتصاد 1 مادة : رياضيات"))
                +row(6,cell("A6","3224001")+cell("B6","20261")+cell("C6","02"))
                +row(7,cell("A7","matricule")+cell("B7","nom")+cell("C7","prenom")+cell("D7","date_n")+cell("E7","01")+cell("F7","02")+cell("G7","03")+cell("H7","09")+cell("I7","05")+cell("J7","obs")+cell("K7","cons"))
                +row(8,cell("E8","Contrôle /10")+cell("F8","TP /20")+cell("G8","Devoir /20")+cell("H8","Examen /20")+cell("I8","Projet /20"))
                +row(9,cell("A9","0012345678901234")+cell("B9","اسم")+cell("C9","طالب")+cell("D9","2010-05-20")+marks)
                +"</sheetData></worksheet>");
        }
        return bytes.toByteArray();
    }
}
