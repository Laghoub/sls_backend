package com.ecole.gestion_scolaire.excellence;

import static com.ecole.gestion_scolaire.excellence.ExcellenceSupport.*;
import java.util.*;

/** Campaign-snapshot filters. All values are bound parameters, not interpolated SQL. */
record ExcellenceSurveyFilters(String cycleCode,Long classId,Long teacherId,Long subjectId,String category,String respondent) {
    ExcellenceSurveyFilters {
        cycleCode=blank(cycleCode);
        if(cycleCode!=null)cycle(cycleCode);
        valid((classId==null||classId>0)&&(teacherId==null||teacherId>0)&&(subjectId==null||subjectId>0),"INVALID_FILTER_ID");
        category=blank(category);
        if(category==null)category="ALL";
        valid(Set.of("ALL","TEACHING","SERVICES").contains(category)||SERVICE_CODES.contains(category),"INVALID_CATEGORY");
        respondent=blank(respondent);
        valid(respondent==null||Set.of("PARENT","STUDENT").contains(respondent),"INVALID_RESPONDENT");
        if(teacherId!=null||subjectId!=null){
            valid("ALL".equals(category)||"TEACHING".equals(category),"INCOMPATIBLE_CATEGORY");
            category="TEACHING";
        }
    }
    private static String blank(String s){return s==null||s.isBlank()?null:s.strip();}
    boolean teaching(){return "ALL".equals(category)||"TEACHING".equals(category);}
    boolean services(){return !"TEACHING".equals(category);}
    String classWhere(List<Object> args) {
        StringBuilder sql=new StringBuilder();
        if(cycleCode!=null){sql.append(" AND ec.cycle_code=?");args.add(cycleCode);}
        if(classId!=null){sql.append(" AND ec.class_id=?");args.add(classId);}
        return sql.toString();
    }
    String questionWhere(List<Object> args){
        StringBuilder sql=new StringBuilder();
        if(teacherId!=null){sql.append(" AND q.teacher_id=?");args.add(teacherId);}
        if(subjectId!=null){sql.append(" AND q.subject_id=?");args.add(subjectId);}
        return sql.toString();
    }
    String categoryWhere(List<Object> args){
        if("ALL".equals(category))return "";
        if("TEACHING".equals(category))return " AND m.question_id IS NOT NULL";
        if("SERVICES".equals(category))return " AND m.service_code IS NOT NULL";
        args.add(category);return " AND m.service_code=?";
    }
}
