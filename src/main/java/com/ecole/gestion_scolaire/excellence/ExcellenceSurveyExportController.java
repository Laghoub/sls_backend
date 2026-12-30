package com.ecole.gestion_scolaire.excellence;

import com.ecole.gestion_scolaire.termevaluation.SurveyReportPdf;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/excellence/admin/campaigns/{id}")
@PreAuthorize("hasRole('ADMIN')")
public class ExcellenceSurveyExportController {
    private final ExcellenceSupport support;
    private final ExcellenceResultsController results;
    private final ExcellenceSurveyAnalyticsController analytics;
    public ExcellenceSurveyExportController(ExcellenceSupport support,ExcellenceResultsController results,ExcellenceSurveyAnalyticsController analytics){
        this.support=support;this.results=results;this.analytics=analytics;
    }
    @GetMapping("/comments/pdf")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_COMMENTAIRES_CONSULTER') and @administrativeModuleAccess.any(authentication, 'EXCELLENCE_ENQUETE_EXPORTER')")
    public ResponseEntity<byte[]> commentsPdf(@PathVariable long id,@RequestParam(required=false) String cycleCode,
            @RequestParam(required=false) Long classId,@RequestParam(required=false) Long teacherId,
            @RequestParam(required=false) Long subjectId,@RequestParam(required=false) String category,
            @RequestParam(required=false) String search){
        var c=support.campaign(id,"");var f=new ExcellenceSurveyFilters(cycleCode,classId,teacherId,subjectId,category,null);
        var rows=results.allCommentsForExport(id,cycleCode,classId,teacherId,subjectId,category,search);
        String scope=scope(id,f)+(search==null||search.isBlank()?"":" | Recherche : "+ExcellenceSupport.clean(search,120,false));
        return pdf("commentaires-enquete-"+id+".pdf",SurveyReportPdf.comments(c.titleFr(),scope,c.minRatings(),rows));
    }
    @GetMapping("/survey-analysis/pdf")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    @PreAuthorize("@administrativeModuleAccess.any(authentication, 'EXCELLENCE_STATISTIQUES_CONSULTER') and @administrativeModuleAccess.any(authentication, 'EXCELLENCE_ENQUETE_EXPORTER')")
    public ResponseEntity<byte[]> statisticsPdf(@PathVariable long id,@RequestParam(required=false) String cycleCode,
            @RequestParam(required=false) Long classId,@RequestParam(required=false) Long teacherId,
            @RequestParam(required=false) Long subjectId,@RequestParam(required=false) String category,
            @RequestParam(required=false) String respondent){
        var c=support.campaign(id,"");var f=new ExcellenceSurveyFilters(cycleCode,classId,teacherId,subjectId,category,respondent);
        var data=Objects.requireNonNull(analytics.analyze(id,cycleCode,classId,teacherId,subjectId,category,respondent).getBody());
        return pdf("statistiques-enquete-"+id+".pdf",SurveyReportPdf.statistics(c.titleFr(),scope(id,f),data));
    }
    private String scope(long id,ExcellenceSurveyFilters f){
        var refs=Objects.requireNonNull(analytics.filters(id).getBody());var parts=new ArrayList<String>();
        if(f.cycleCode()!=null)parts.add("Cycle : "+SurveyReportPdf.label(f.cycleCode()));
        if(f.classId()!=null)parts.add("Classe : "+name(refs.get("classes"),"class_id","class_name",f.classId()));
        if(f.teacherId()!=null)parts.add("Enseignant : "+name(refs.get("assignments"),"teacher_id","teacher_name",f.teacherId()));
        if(f.subjectId()!=null)parts.add("Matière : "+name(refs.get("assignments"),"subject_id","subject_name",f.subjectId()));
        parts.add(SurveyReportPdf.label(f.category()));
        if(f.respondent()!=null)parts.add(SurveyReportPdf.label(f.respondent()));
        return "Filtres : "+String.join(" | ",parts);
    }
    private static String name(Object refs,String idKey,String labelKey,long id){
        if(refs instanceof List<?> list)for(Object item:list)
            if(item instanceof Map<?,?> row&&row.get(idKey) instanceof Number n&&n.longValue()==id)
                return Objects.toString(row.get(labelKey),"Référence "+id);
        return "Référence "+id;
    }
    private static ResponseEntity<byte[]> pdf(String filename,byte[] bytes){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF)
            .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+filename+"\"").body(bytes);
    }
}
