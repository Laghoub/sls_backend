package com.ecole.gestion_scolaire.digitization;

import java.math.*;
import java.util.*;

/**
 * Pure, deterministic analysis of already authorized and published bulletin payloads.
 * No database access, no predictions, no external AI service, no change to the official formula.
 */
public final class BulletinAnalytics {
    private BulletinAnalytics(){}
    private static final BigDecimal TEN=BigDecimal.TEN,TWENTY=BigDecimal.valueOf(20),TWO=BigDecimal.valueOf(2),
        THREE=BigDecimal.valueOf(3),FOURTEEN=BigDecimal.valueOf(14);
    private static final MathContext MC=MathContext.DECIMAL128;

    private static Map<String,Object> map(Object... kv){
        var m=new LinkedHashMap<String,Object>();
        for(int i=0;i<kv.length;i+=2)m.put((String)kv[i],kv[i+1]);
        return m;
    }
    private static BigDecimal decimal(Object value){
        if(value==null)return null;
        try{return new BigDecimal(value.toString());}catch(NumberFormatException ignored){return null;}
    }
    private static BigDecimal round(BigDecimal value){return value==null?null:value.setScale(2,RoundingMode.HALF_UP);}
    private static BigDecimal score(Object value){
        BigDecimal n=decimal(value);return n!=null&&n.signum()>=0&&n.compareTo(TWENTY)<=0?n:null;
    }
    private static boolean yes(Object value){return Boolean.TRUE.equals(value);}
    private static String text(Map<String,Object> r,String key){return Objects.toString(r.get(key),"");}
    private static int term(Map<String,Object> r){return r.get("term") instanceof Number n?n.intValue():0;}
    private static boolean sameYear(Map<String,Object> a,Map<String,Object> b){return Objects.equals(a.get("schoolYearId"),b.get("schoolYearId"));}
    @SuppressWarnings("unchecked")
    private static List<Map<String,Object>> rows(Object value){
        if(!(value instanceof List<?> list))return List.of();
        return list.stream().filter(Map.class::isInstance).map(v->(Map<String,Object>)v).toList();
    }
    @SuppressWarnings("unchecked")
    private static Map<String,Object> object(Object v){return v instanceof Map<?,?> m?(Map<String,Object>)m:Map.of();}
    private static boolean bonus(Map<String,Object> subject){return BulletinRules.bonus(text(subject,"key"));}
    private static boolean included(Map<String,Object> subject){return yes(subject.get("included"))&&!yes(subject.get("exempt"))&&!bonus(subject);}
    private static BigDecimal average(Map<String,Object> s){
        return included(s)&&"CALCULATED".equals(text(s,"status"))?score(s.get("average")):null;
    }
    private static BigDecimal normalized(Object v){
        var cell=object(v);
        if(!"GRADED".equals(text(cell,"mark_status")))return null;
        BigDecimal mark=decimal(cell.get("score")),max=decimal(cell.get("max_score"));
        if(mark==null||max==null||mark.signum()<0||max.signum()<=0||mark.compareTo(max)>0)return null;
        return mark.multiply(TWENTY,MC).divide(max,MC);
    }
    private static BigDecimal mean(List<BigDecimal> values){
        return values.isEmpty()?null:values.stream().reduce(BigDecimal.ZERO,BigDecimal::add).divide(BigDecimal.valueOf(values.size()),MC);
    }
    private static BigDecimal testMean(Map<String,Object> s){
        return mean(rows(s.get("tests")).stream().map(BulletinAnalytics::normalized).filter(Objects::nonNull).toList());
    }
    private static BigDecimal difference(BigDecimal a,BigDecimal b){return a==null||b==null?null:round(a.subtract(b));}
    private static String band(BigDecimal a){
        return a==null?"NOT_AVAILABLE":a.compareTo(FOURTEEN)>=0?"STRENGTH":a.compareTo(TEN)>=0?"CONSOLIDATE":"PRIORITY";
    }
    private static boolean complete(Map<String,Object> r){
        return yes(r.get("complete"))&&yes(r.get("coefficientsConfirmed"))&&decimal(r.get("generalAverage"))!=null;
    }
    private static Map<String,BigDecimal> coefficients(Map<String,Object> r){
        var m=new TreeMap<String,BigDecimal>();
        for(var s:rows(r.get("subjects")))if(included(s)){
            BigDecimal c=decimal(s.get("coefficient"));
            if(c!=null)m.put(text(s,"key"),c.stripTrailingZeros());
        }
        return m;
    }
    private static boolean comparable(Map<String,Object> a,Map<String,Object> b){
        return complete(a)&&complete(b)&&sameYear(a,b)&&Objects.equals(a.get("profile"),b.get("profile"))
            &&coefficients(a).equals(coefficients(b))&&Objects.equals(a.get("_analysisFormula"),b.get("_analysisFormula"));
    }
    private static String arabicSubject(Map<String,Object> s){
        String official=text(s,"officialSubject");
        return official.codePoints().anyMatch(cp->Character.UnicodeScript.of(cp)==Character.UnicodeScript.ARABIC)?official:
            switch(text(s,"key")){
                case "ar"->"اللغة العربية";case "fr"->"اللغة الفرنسية";case "en"->"اللغة الإنجليزية";case "math"->"الرياضيات";
                case "nat"->"علوم الطبيعة والحياة";case "phys"->"العلوم الفيزيائية";case "hist"->"التاريخ والجغرافيا";
                case "islam"->"التربية الإسلامية";case "civil"->"التربية المدنية";case "it"->"الإعلام الآلي";
                case "tech"->"التكنولوجيا";case "sport"->"التربية البدنية";case "art"->"التربية التشكيلية";
                case "music"->"التربية الموسيقية";case "tam"->"اللغة الأمازيغية";case "philo"->"الفلسفة";
                case "account"->"التسيير المحاسبي والمالي";case "eco"->"الاقتصاد والمناجمنت";case "law"->"القانون";case "lang3"->"اللغة الأجنبية الثالثة";
                default->text(s,"subject");
            };
    }
    private static Map<String,Object> recommendation(String code,String priority,String key,String title,String titleAr,String detail,String detailAr){
        return map("code",code,"priority",priority,"subjectKey",key,"title",title,"titleAr",titleAr,"detail",detail,"detailAr",detailAr);
    }
    private static String advice(String key,boolean ar){
        return switch(key){
            case "ar","fr","en","tam","lang3"->ar?"اقرأ نصا قصيرا بانتظام، واكتب ملخصا وصحح الأخطاء مع الأستاذ.":"Lire régulièrement un texte court, rédiger un résumé et corriger les erreurs avec l'enseignant.";
            case "math","phys","account","tech","it"->ar?"أعد حل التمارين المصححة، ثم جرب تمارين مشابهة دون النظر إلى الحل.":"Refaire des exercices corrigés, puis essayer des exercices similaires sans regarder la solution.";
            case "hist","civil","islam","law","philo","eco","nat"->ar?"لخص الدرس بأسلوبك، ثم حاول الإجابة عن أسئلة قصيرة دون الرجوع إلى الملخص.":"Résumer le cours avec ses propres mots, puis répondre à quelques questions sans consulter la fiche.";
            default->ar?"راجع النقاط التي صعبت عليك مع الأستاذ وضع هدفا صغيرا لكل حصة مراجعة.":"Revoir avec l'enseignant les points difficiles et se fixer un petit objectif pour chaque séance de révision.";
        };
    }

    /** Adds chart-ready data below one bulletin. History is limited to this child's same school year, through the selected term. */
    public static Map<String,Object> analyze(Map<String,Object> current,List<Map<String,Object>> reports){
        List<Map<String,Object>> subjects=rows(current.get("subjects"));
        boolean descriptive="1AP".equals(text(current,"profile"))||"DESCRIPTIVE".equals(text(current,"status"));
        boolean confirmed=yes(current.get("coefficientsConfirmed")),full=complete(current);

        // A class transfer can produce multiple bulletins for one term. Never average those together.
        var byTerm=new TreeMap<Integer,List<Map<String,Object>>>();
        for(var report:reports)if(sameYear(current,report)&&term(report)>0&&term(report)<=term(current))
            byTerm.computeIfAbsent(term(report),k->new ArrayList<>()).add(report);
        byTerm.putIfAbsent(term(current),List.of(current));
        var history=new ArrayList<Map<String,Object>>();
        Map<String,Object> previous=null;
        boolean ambiguous=false;
        for(var entry:byTerm.entrySet()){
            int t=entry.getKey();
            if(t==term(current)){
                history.add(map("term",t,"average",full?round(decimal(current.get("generalAverage"))):null,
                    "className",current.get("className"),"profile",current.get("profile"),"comparable",full));
                if(entry.getValue().size()>1)ambiguous=true;
                continue;
            }
            if(entry.getValue().size()!=1){ambiguous=true;continue;}
            var r=entry.getValue().get(0);
            history.add(map("term",t,"average",complete(r)?round(decimal(r.get("generalAverage"))):null,
                "className",r.get("className"),"profile",r.get("profile"),"comparable",comparable(current,r)));
            // Only compare with the immediately preceding available, unambiguous report.
            previous=r;
        }
        // Do not jump over a term with ambiguous duplicate reports.
        Integer latestPrior=byTerm.lowerKey(term(current));
        if(latestPrior!=null&&byTerm.get(latestPrior).size()!=1)previous=null;
        boolean canCompare=previous!=null&&comparable(current,previous);
        BigDecimal delta=canCompare?difference(decimal(current.get("generalAverage")),decimal(previous.get("generalAverage"))):null;
        Map<String,Map<String,Object>> priorSubjects=new HashMap<>();
        boolean subjectComparable=previous!=null&&Objects.equals(current.get("profile"),previous.get("profile"));
        if(subjectComparable)for(var s:rows(previous.get("subjects")))priorSubjects.put(text(s,"key"),s);

        BigDecimal denominator=decimal(current.get("coefficientTotal"));
        boolean simulation=full&&denominator!=null&&denominator.signum()>0;
        var chart=new ArrayList<Map<String,Object>>();var graded=new ArrayList<Map<String,Object>>();
        var comparisons=new ArrayList<Map<String,Object>>();
        int expected=0,available=0,exempt=0,excluded=0,bonusCount=0,descriptiveCount=0,missing=0;
        for(var s:subjects){
            String key=text(s,"key"),name=text(s,"subject"),arName=arabicSubject(s);
            BigDecimal coefficient=decimal(s.get("coefficient"));
            BigDecimal avg=descriptive?null:average(s);
            if(!yes(s.get("included")))excluded++;else if(yes(s.get("exempt")))exempt++;else if(bonus(s))bonusCount++;
            else if(descriptive){descriptiveCount++;}else{expected++;if(avg!=null)available++;else missing++;}
            boolean eligible=included(s)&&!descriptive;
            // Do not use exempt, excluded, bonus, conflicting or missing values for recommendations.
            BigDecimal cc=eligible?round(normalized(s.get("controlContinuous"))):null;
            BigDecimal tests=eligible?round(testMean(s)):null;
            BigDecimal practical=eligible?round(normalized(s.get("practicalOrOral"))):null;
            BigDecimal exam=eligible?round(normalized(s.get("exam"))):null;
            if(eligible&&"CONFLICT".equals(text(s,"status")))cc=tests=practical=exam=null;
            BigDecimal gap=difference(exam,cc);
            BigDecimal prior=avg==null||!priorSubjects.containsKey(key)?null:average(priorSubjects.get(key));
            BigDecimal needed=avg==null?null:round(TEN.subtract(avg).max(BigDecimal.ZERO));
            BigDecimal target=avg==null||avg.compareTo(TEN)>=0?null:round(avg.add(TWO).min(TEN));
            BigDecimal gain=avg==null?null:round(TWO.min(TWENTY.subtract(avg)));
            BigDecimal impact=simulation&&avg!=null&&coefficient!=null&&coefficient.signum()>0?
                round(gain.multiply(coefficient,MC).divide(denominator,MC)):null;
            BigDecimal priorityWeight=avg==null?null:round(needed.multiply(confirmed&&coefficient!=null&&coefficient.signum()>0?coefficient:BigDecimal.ONE,MC));
            var item=map("key",key,"subject",name,"subjectAr",arName,"status",text(s,"status"),
                "included",yes(s.get("included")),"exempt",yes(s.get("exempt")),"bonus",bonus(s),
                "coefficient",coefficient,"average",round(avg),"band",band(avg),
                "controlContinuous",cc,"testsAverage",tests,"practicalOrOral",practical,"exam",exam,
                "examVsContinuous",gap,"previousAverage",round(prior),"change",difference(avg,prior),
                "pointsTo10",needed,"suggestedTarget",target,"priorityWeight",priorityWeight,"possibleGain",gain,"estimatedGeneralGain",impact);
            chart.add(item);
            if(avg!=null)graded.add(item);
            if(eligible&&(cc!=null||tests!=null||practical!=null||exam!=null))comparisons.add(item);
        }
        Comparator<Map<String,Object>> byAverage=Comparator.comparing(s->decimal(s.get("average")));
        Comparator<Map<String,Object>> byPriority=Comparator.<Map<String,Object>,BigDecimal>comparing(s->decimal(s.get("priorityWeight"))).reversed().thenComparing(byAverage);
        var strengths=graded.stream().filter(s->"STRENGTH".equals(s.get("band"))).sorted(byAverage.reversed()).limit(3).toList();
        var priorities=graded.stream().filter(s->"PRIORITY".equals(s.get("band"))).sorted(byPriority).limit(3).toList();
        var consolidate=graded.stream().filter(s->"CONSOLIDATE".equals(s.get("band"))).sorted(byAverage).toList();
        long strongCount=graded.stream().filter(s->"STRENGTH".equals(s.get("band"))).count();
        long lowCount=graded.stream().filter(s->"PRIORITY".equals(s.get("band"))).count();
        BigDecimal spread=graded.size()<2?null:difference(decimal(Collections.max(graded,byAverage).get("average")),decimal(Collections.min(graded,byAverage).get("average")));
        var distribution=List.of(map("band","PRIORITY","label","Moins de 10","labelAr","أقل من 10","count",lowCount),
            map("band","CONSOLIDATE","label","De 10 à moins de 14","labelAr","من 10 إلى أقل من 14","count",graded.size()-lowCount-strongCount),
            map("band","STRENGTH","label","14 et plus","labelAr","14 فما فوق","count",strongCount));

        // Chart-ready published subject averages over the same year, without merging
        // duplicate bulletins after class transfers. A difference is shown only
        // for the same curriculum profile in the previous unambiguous bulletin.
        var subjectHistory=new ArrayList<Map<String,Object>>();
        if(!descriptive)for(var s:graded){
            String key=text(s,"key");var points=new ArrayList<Map<String,Object>>();
            for(var entry:byTerm.entrySet()){
                Map<String,Object> r=entry.getKey()==term(current)?current:
                    entry.getValue().size()==1?entry.getValue().get(0):null;
                if(r==null)continue;
                var match=rows(r.get("subjects")).stream().filter(x->key.equals(text(x,"key"))).findFirst().orElse(null);
                BigDecimal value=match==null?null:average(match);
                points.add(map("term",entry.getKey(),"average",round(value),"className",r.get("className"),
                    "comparable",Objects.equals(current.get("profile"),r.get("profile"))));
            }
            subjectHistory.add(map("key",key,"subject",s.get("subject"),"subjectAr",s.get("subjectAr"),"points",points));
        }
        var progress=graded.stream().filter(s->s.get("change")!=null&&decimal(s.get("change")).signum()>0)
            .sorted(Comparator.<Map<String,Object>,BigDecimal>comparing(s->decimal(s.get("change"))).reversed()).limit(3).toList();
        var drops=graded.stream().filter(s->s.get("change")!=null&&decimal(s.get("change")).signum()<0)
            .sorted(Comparator.comparing(s->decimal(s.get("change")))).limit(3).toList();
        var recommendations=new ArrayList<Map<String,Object>>();
        if(descriptive)recommendations.add(recommendation("DESCRIPTIVE","INFO",null,"Suivre les appréciations","متابعة تقديرات الأستاذ",
            "Ce niveau est évalué de manière descriptive. Discutez des acquis et des objectifs avec l'enseignant.","هذا المستوى قائم على التقييم الوصفي. ناقش المكتسبات والأهداف مع الأستاذ."));
        else if(!full)recommendations.add(recommendation("PARTIAL","INFO",null,"Analyse provisoire","تحليل جزئي",
            "Le bulletin ne dispose pas encore d'une moyenne générale confirmée. L'analyse utilise uniquement les notes publiées et calculables.","المعدل العام غير مؤكد بعد. يعتمد التحليل فقط على العلامات المنشورة والقابلة للحساب."));
        for(var s:priorities){
            String key=text(s,"key");
            recommendations.add(recommendation("SUBJECT_PRIORITY","HIGH",key,"Renforcer : "+text(s,"subject"),"تعزيز المستوى في "+text(s,"subjectAr"),
                advice(key,false),advice(key,true)));
        }
        // Compare available published components without claiming to know the cause of the gap.
        var examGaps=comparisons.stream().filter(s->s.get("examVsContinuous")!=null)
            .sorted(Comparator.comparing(s->decimal(s.get("examVsContinuous")))).toList();
        examGaps.stream().filter(s->decimal(s.get("examVsContinuous")).compareTo(THREE.negate())<=0).findFirst().ifPresent(s->
            recommendations.add(recommendation("EXAM_GAP","MEDIUM",text(s,"key"),"Préparer les examens : "+text(s,"subject"),"التحضير للاختبارات في "+text(s,"subjectAr"),
                "La note d'examen est inférieure d'au moins 3 points au contrôle continu. Essayer des exercices en temps limité et reprendre les erreurs avec l'enseignant.",
                "علامة الاختبار أقل من التقويم المستمر بثلاث نقاط على الأقل. جرب تمارين محددة الوقت وراجع الأخطاء مع الأستاذ.")));
        examGaps.stream().filter(s->decimal(s.get("examVsContinuous")).compareTo(THREE)>=0&&decimal(s.get("controlContinuous")).compareTo(TEN)<0).findFirst().ifPresent(s->
            recommendations.add(recommendation("CONTINUOUS_GAP","MEDIUM",text(s,"key"),"Régularité : "+text(s,"subject"),"المواظبة في "+text(s,"subjectAr"),
                "La note d'examen est supérieure au contrôle continu. Prévoir des révisions courtes et régulières et vérifier les devoirs.",
                "علامة الاختبار أعلى من التقويم المستمر. خطط لمراجعات قصيرة ومنتظمة وتحقق من إنجاز الواجبات.")));
        if(!strengths.isEmpty()){
            var s=strengths.get(0);recommendations.add(recommendation("KEEP_STRENGTH","ENCOURAGEMENT",text(s,"key"),
                "Poursuivre les efforts : "+text(s,"subject"),"مواصلة الجهود في "+text(s,"subjectAr"),
                "C'est un point fort du bulletin. Continuer les révisions pour consolider les acquis et s'appuyer sur les habitudes de travail efficaces.",
                "هذه نقطة قوة في كشف العلامات. واصل المراجعة لتثبيت المكتسبات والاستفادة من عادات العمل المفيدة."));
        }else if(!descriptive&&priorities.isEmpty()&&!consolidate.isEmpty()){
            recommendations.add(recommendation("CONSOLIDATE","MEDIUM",null,"Consolider les acquis","تثبيت المكتسبات",
                "Revoir régulièrement les leçons et fixer un objectif réaliste dans une matière à la fois.","راجع الدروس بانتظام وضع هدفا واقعيا في مادة واحدة كل مرة."));
        }
        if(delta!=null&&delta.signum()!=0)recommendations.add(recommendation("TERM_TREND",delta.signum()>0?"ENCOURAGEMENT":"MEDIUM",null,
            delta.signum()>0?"Progression depuis le précédent bulletin":"Faire le point sur le trimestre",
            delta.signum()>0?"تحسن مقارنة بالفصل السابق":"مراجعة نتائج الفصل",
            delta.signum()>0?"La moyenne générale a augmenté. Conserver les habitudes de révision qui fonctionnent.":"La moyenne générale a diminué. Reprendre les objectifs avec l'enfant et ses enseignants, sans tirer de conclusion d'une seule évolution.",
            delta.signum()>0?"ارتفع المعدل العام. حافظ على عادات المراجعة الناجحة.":"انخفض المعدل العام. ناقش الأهداف مع التلميذ وأساتذته دون استخلاص أحكام من تغير واحد."));
        if(recommendations.isEmpty())recommendations.add(recommendation("WAIT","INFO",null,"Consulter les résultats publiés","الاطلاع على النتائج المنشورة",
            "Les recommandations seront enrichies lorsque davantage de résultats seront disponibles.","ستضاف توصيات عند توفر المزيد من النتائج."));

        var scenario=graded.stream().filter(s->s.get("estimatedGeneralGain")!=null&&decimal(s.get("possibleGain")).signum()>0)
            .sorted(Comparator.<Map<String,Object>,BigDecimal>comparing(s->decimal(s.get("estimatedGeneralGain"))).reversed()).limit(3).toList();
        return map("version",1,"status",descriptive?"DESCRIPTIVE":full?"COMPLETE":"PARTIAL","scaleMax",20,
            "generalAverage",full?round(decimal(current.get("generalAverage"))):null,"coefficientsConfirmed",confirmed,
            "coverage",map("expectedSubjects",expected,"availableSubjects",available,"missingSubjects",missing,"exemptSubjects",exempt,
                "excludedSubjects",excluded,"bonusSubjects",bonusCount,"descriptiveSubjects",descriptiveCount,
                "rate",expected==0?null:round(BigDecimal.valueOf(100L*available).divide(BigDecimal.valueOf(expected),MC))),
            "subjectScores",chart,"assessmentComparison",comparisons,"distribution",distribution,
            "strengths",strengths,"priorities",priorities,"consolidate",consolidate,"spread",spread,
            "history",history,"subjectHistory",subjectHistory,"progressBySubject",progress,"declineBySubject",drops,"trend",map("previousTerm",previous==null?null:term(previous),"comparable",canCompare,
                "change",delta,"ambiguousHistory",ambiguous),
            "scenario",map("available",simulation,"items",scenario,"note","Estimation indicative : effet isolé d'une hausse maximale de 2 points dans la matière, avec les autres résultats inchangés. Ce n'est pas une prédiction.",
                "noteAr","تقدير إرشادي لأثر رفع معدل المادة بنقطتين كحد أقصى مع ثبات بقية النتائج. ليس توقعا للمستقبل."),
            "recommendations",recommendations,
            "method","Analyse des notes officielles publiées de cet élève uniquement. Les matières dispensées, exclues et bonus ne sont pas utilisées dans la répartition des moyennes. Aucune comparaison avec d'autres élèves.");
    }
}
