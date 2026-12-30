package com.ecole.gestion_scolaire.digitization;

import org.w3c.dom.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;
import java.math.BigDecimal;
import java.nio.*;
import java.nio.charset.*;
import java.net.URI;
import java.time.*;
import java.time.format.*;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/**
 * Read-only, bounded TXT / OOXML reader for the observed state templates.
 * No formula evaluation, external references or file extraction. Grade reading is opt-in.
 */
public final class DigitizationFiles {
    public static final int MAX_FILE = 8 * 1024 * 1024;
    private static final int MAX_INFLATED = 32 * 1024 * 1024;
    private static final int MAX_ROWS = 10000;
    private static final Pattern TITLE = Pattern.compile(
        "السنة الدراسية\\s*:\\s*(\\d{4})\\s*[-/]\\s*(\\d{4})\\s+الفوج التربوي\\s*:\\s*(.+?)\\s+مادة\\s*:\\s*(.+)$");
    public record Group(String label,String stream,String code) {
        public String key() { return normalized(label); }
    }
    public record Pupil(Group group,String lastName,String firstName,String number,LocalDate birthDate) {
        public String nameKey() { return normalized(lastName)+"|"+normalized(firstName); }
    }
    public record SheetRef(Group group,int term,String subjectCode,String subjectLabel) {}
    public record Parsed(String type,Integer startYear,List<Group> groups,List<Pupil> pupils,List<SheetRef> sheets,List<String> warnings) {}
    /** Exact official component; blank, absence and exemption are distinct from a numerical zero. */
    public enum GradeStatus { GRADED, MISSING, ABSENT, EXEMPT }
    public record GradeComponent(String code,String label,int order,BigDecimal maxScore,BigDecimal score,GradeStatus status) {}
    public record OfficialGradeRow(Pupil pupil,SheetRef subject,List<GradeComponent> components,String observation,String advice) {}
    public record GradeWorkbook(Parsed identities,List<OfficialGradeRow> rows) {}
    private record GradeColumn(String column,String code,String label,int order,BigDecimal maxScore) {}
    private record GradeLayout(List<GradeColumn> columns,String observation,String advice) {}
    private record Cell(String value,boolean numeric,boolean formula) {}
    private DigitizationFiles() {}

    public static String normalized(String s) {
        if(s==null)return "";
        return Normalizer.normalize(s,Normalizer.Form.NFKC)
            .replaceAll("[\\p{M}ـ]", "").replaceAll("[\\p{Cf}]", "")
            .replaceAll("[\\p{Z}\\s]+"," ").strip().toLowerCase(Locale.ROOT);
    }
    /** Known bilingual stream labels in the supplied roster exports. Other labels remain exact. */
    static String streamKey(String value) {
        String key=normalized(value);
        if(key.codePoints().noneMatch(c->Character.UnicodeScript.of(c)==Character.UnicodeScript.ARABIC)){
            key=Normalizer.normalize(key,Normalizer.Form.NFD).replaceAll("[\\p{M}]","");
        }
        return switch(key) {
            case "جذع مشترك آداب","جدع مشترك آداب","lettres","tronc commun lettres" -> "tronc-commun-lettres";
            case "جذع مشترك علوم وتكنولوجيا","جدع مشترك علوم وتكنولوجيا","sciences et technologie","tronc commun sciences et technologie" -> "tronc-commun-sciences";
            case "تسيير واقتصاد","gestion et economie" -> "gestion-economie";
            case "علوم تجريبية","sciences experimentales" -> "sciences-experimentales";
            case "لغات أجنبية","لغات اجنبية","langues etrangeres" -> "langues-etrangeres";
            case "رياضيات","mathematiques" -> "mathematiques";
            case "تقني رياضي","technique mathematique","technique mathematiques" -> "technique-mathematique";
            case "آداب وفلسفة","اداب وفلسفة","lettres et philosophie" -> "lettres-philosophie";
            default -> key;
        };
    }
    private static boolean headerIs(String actual,String... aliases){
        String key=normalized(actual);
        if(key.codePoints().noneMatch(c->Character.UnicodeScript.of(c)==Character.UnicodeScript.ARABIC))
            key=Normalizer.normalize(key,Normalizer.Form.NFD).replaceAll("[\\p{M}]","");
        final String normalizedHeader=key;
        return Arrays.stream(aliases).anyMatch(normalizedHeader::equals);
    }
    static String clean(String s,int max,String field,boolean required) {
        String v=s==null?"":s.replace("\uFEFF","").replaceAll("[\\p{Z}\\s]+"," ").strip();
        if((required&&v.isEmpty())||v.length()>max||v.codePoints().anyMatch(Character::isISOControl))
            throw invalid(field+" invalide.");
        return v;
    }
    private static IllegalArgumentException invalid(String reason) { return new IllegalArgumentException(reason); }
    public static Parsed parse(String filename,byte[] bytes) {
        if(bytes==null||bytes.length==0||bytes.length>MAX_FILE)throw invalid("Fichier vide ou trop volumineux (8 Mo maximum).");
        String lower=Objects.toString(filename,"").toLowerCase(Locale.ROOT);
        if(lower.endsWith(".txt")||lower.endsWith(".tsv"))return txt(bytes);
        if(lower.endsWith(".xlsx"))return xlsx(bytes,null);
        throw invalid("Formats acceptés : TXT/TSV UTF-8 ou XLSX.");
    }

    /** Separate opt-in path: phase 1 continues to read identities only. */
    public static GradeWorkbook parseGrades(String filename,byte[] bytes) {
        if(bytes==null||bytes.length==0||bytes.length>MAX_FILE)throw invalid("Fichier vide ou trop volumineux (8 Mo maximum).");
        if(!Objects.toString(filename,"").toLowerCase(Locale.ROOT).endsWith(".xlsx"))
            throw invalid("Seul un classeur XLSX officiel est accepté pour les notes.");
        List<OfficialGradeRow> grades=new ArrayList<>();
        Parsed parsed=xlsx(bytes,grades);
        if(grades.isEmpty())throw invalid("Aucune ligne de notes dans le classeur.");
        if(grades.stream().allMatch(r->r.observation()==null&&r.advice()==null
            &&r.components().stream().allMatch(c->c.status()==GradeStatus.MISSING)))
            throw invalid("Le classeur ne contient aucune note, absence, dispense ou appréciation. Un modèle vide ne peut pas remplacer des résultats.");
        return new GradeWorkbook(parsed,List.copyOf(grades));
    }

    private static Parsed txt(byte[] bytes) {
        final String text;
        try {
            text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString().replaceFirst("^\uFEFF","");
        } catch(CharacterCodingException ex) { throw invalid("Le fichier texte doit être encodé en UTF-8."); }
        String[] lines=text.split("\\R",-1);
        if(lines.length>MAX_ROWS+10)throw invalid("Liste trop longue.");
        if(lines.length<2)throw invalid("La liste ne contient aucune ligne élève.");
        String[] header=lines[0].split("\\t",-1);
        boolean hasNumber=header.length==5&&headerIs(header[0],"matricule","رقم التسجيل","رقم التعريف");
        int shift=hasNumber?1:0;
        if(header.length!=4+shift||!headerIs(header[shift],"nom","اللقب")||!headerIs(header[shift+1],"prenom","الاسم")
            ||!headerIs(header[shift+2],"classe","القسم")||!headerIs(header[shift+3],"filiere","الشعبة"))
            throw invalid("En-tête attendu : Matricule (facultatif), Nom, Prénom, Classe, Filière, ou les intitulés arabes correspondants, séparés par des tabulations.");
        Map<String,Group> groups=new LinkedHashMap<>();
        Map<String,Pupil> pupils=new LinkedHashMap<>();
        for(int i=1;i<lines.length;i++) {
            if(lines[i].isBlank())continue;
            String[] f=lines[i].split("\\t",-1);
            if(f.length!=4+shift)throw invalid("Ligne "+(i+1)+" : "+(4+shift)+" colonnes attendues.");
            Group g=new Group(clean(f[shift+2],200,"Classe",true),clean(f[shift+3],150,"Filière",false),null);
            Group previous=groups.putIfAbsent(g.key(),g);
            if(previous!=null&&!streamKey(previous.stream()).equals(streamKey(g.stream())))
                throw invalid("Filières contradictoires pour une même classe (ligne "+(i+1)+").");
            String number=null;
            if(hasNumber){
                number=clean(f[0],32,"Matricule officiel",true);
                if(!number.matches("[0-9]{1,32}"))
                    throw invalid("Matricule officiel invalide à la ligne "+(i+1)+". Conservez tous les chiffres sous forme de texte, y compris les zéros initiaux.");
            }
            Pupil p=new Pupil(g,clean(f[shift],100,"Nom",true),clean(f[shift+1],100,"Prénom",true),number,null);
            String key=hasNumber?number:g.key()+"\u0000"+p.nameKey();
            if(pupils.putIfAbsent(key,p)!=null)
                throw invalid(hasNumber?"Matricule officiel répété à la ligne "+(i+1)+"."
                    :"Homonyme ou doublon à la ligne "+(i+1)+" : utilisez une liste avec matricules pour distinguer les élèves.");
        }
        if(pupils.isEmpty())throw invalid("Aucun élève dans la liste.");
        return new Parsed("TXT",null,List.copyOf(groups.values()),List.copyOf(pupils.values()),List.of(),
            hasNumber?List.of("Matricules officiels conservés comme texte. Les dates de naissance absentes seront complétées lors des imports XLSX.")
                :List.of("Liste sans matricule officiel ni date de naissance : associations manuelles provisoires, à enrichir avec un XLSX ou un TXT avec matricules."));
    }

    private static Map<String,byte[]> unzip(byte[] bytes) throws IOException {
        Map<String,byte[]> parts=new HashMap<>();
        int total=0,count=0;
        try(ZipInputStream z=new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for(ZipEntry e;(e=z.getNextEntry())!=null;) {
                if(++count>512)throw invalid("Archive Excel trop complexe.");
                String key=e.getName();
                if(e.isDirectory())continue;
                if(key.startsWith("/")||key.contains("\\")||Arrays.asList(key.split("/")).contains("..")||parts.containsKey(key))
                    throw invalid("Archive Excel invalide.");
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                byte[] buf=new byte[8192];
                for(int n;(n=z.read(buf))!=-1;) {
                    total+=n;
                    if(total>MAX_INFLATED)throw invalid("Archive Excel trop volumineuse après décompression.");
                    out.write(buf,0,n);
                }
                parts.put(key,out.toByteArray());
            }
        }
        return parts;
    }
    private static Document xml(Map<String,byte[]> parts,String path) throws Exception {
        byte[] bytes=parts.get(path);
        if(bytes==null)throw invalid("Composant Excel manquant.");
        DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);f.setXIncludeAware(false);f.setExpandEntityReferences(false);
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        f.setFeature("http://xml.org/sax/features/external-general-entities",false);
        f.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
        f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
        var builder=f.newDocumentBuilder();
        builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());
        return builder.parse(new ByteArrayInputStream(bytes));
    }
    private static List<Element> elements(Node node,String tag) {
        NodeList list=node instanceof Document d?d.getElementsByTagNameNS("*",tag):((Element)node).getElementsByTagNameNS("*",tag);
        List<Element> out=new ArrayList<>(list.getLength());
        for(int i=0;i<list.getLength();i++)out.add((Element)list.item(i));
        return out;
    }
    private static String text(Element e,String tag) {
        List<Element> values=elements(e,tag);
        return values.isEmpty()?"":values.get(0).getTextContent();
    }
    private static String richText(Element e) {
        StringBuilder s=new StringBuilder();
        for(Element t:elements(e,"t"))s.append(t.getTextContent());
        return s.toString();
    }
    private static Map<Integer,Map<String,Cell>> cells(Document doc,List<String> shared) {
        Map<Integer,Map<String,Cell>> rows=new TreeMap<>();
        for(Element e:elements(doc,"c")) {
            String address=e.getAttribute("r");
            if(!address.matches("[A-Z]{1,3}[1-9][0-9]{0,6}"))throw invalid("Adresse de cellule invalide.");
            int digits=0;while(Character.isLetter(address.charAt(digits)))digits++;
            int row=Integer.parseInt(address.substring(digits));
            String col=address.substring(0,digits);
            if(row>MAX_ROWS)throw invalid("Feuille trop longue.");
            String t=e.getAttribute("t"),v=text(e,"v");
            boolean formula=!elements(e,"f").isEmpty();
            if("s".equals(t))v=shared.get(Integer.parseInt(v));
            else if("inlineStr".equals(t))v=richText(e);
            boolean numeric=t.isEmpty()||"n".equals(t);
            if(rows.computeIfAbsent(row,k->new HashMap<>()).put(col,new Cell(v,numeric,formula))!=null)
                throw invalid("Cellule en double.");
        }
        return rows;
    }
    private static Cell cell(Map<Integer,Map<String,Cell>> rows,int row,String col) {
        return rows.getOrDefault(row,Map.of()).getOrDefault(col,new Cell("",false,false));
    }
    private static String value(Map<Integer,Map<String,Cell>> rows,int row,String col) {
        Cell c=cell(rows,row,col);
        if(c.formula())throw invalid("Formule non autorisée dans les champs d'identification.");
        return c.value();
    }
    private static String stableNumber(Cell c,List<String> warnings) {
        if(c.formula())throw invalid("Matricule sous forme de formule interdit.");
        String v=c.value().strip();
        if(c.numeric()) {
            try {v=new BigDecimal(v).toBigIntegerExact().toString();}
            catch(ArithmeticException|NumberFormatException e){throw invalid("Matricule numérique invalide.");}
            if(v.length()>15)throw invalid("Matricule de plus de 15 chiffres stocké comme nombre Excel : précision incertaine. Utilisez le format texte original.");
            if(!warnings.contains("Matricule numérique court lu sans zéros initiaux éventuels."))
                warnings.add("Matricule numérique court lu sans zéros initiaux éventuels.");
        }
        if(!v.matches("[0-9]{1,32}"))throw invalid("Matricule officiel invalide.");
        return v;
    }
    private static LocalDate birth(Cell c) {
        if(c.formula())throw invalid("Date de naissance sous forme de formule interdite.");
        String v=c.value().strip();if(v.isEmpty())return null;
        for(String pattern:List.of("uuuu-MM-dd","dd-MM-uuuu","dd/MM/uuuu","uuuu/MM/dd")) {
            try {return LocalDate.parse(v,DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT));}
            catch(DateTimeParseException ignored){}
        }
        throw invalid("Date de naissance non reconnue (texte JJ-MM-AAAA ou AAAA-MM-JJ attendu).");
    }
    /** A worksheet target is an OOXML package URI, never a Windows/Linux filesystem path. */
    private static String worksheetPath(String target) {
        try {
            URI relative=URI.create(target);
            if(target.isBlank()||relative.isAbsolute()||relative.isOpaque()||relative.getRawAuthority()!=null
                ||relative.getRawQuery()!=null||relative.getRawFragment()!=null)
                throw invalid("Chemin de feuille Excel inattendu.");
            String part=URI.create("/xl/workbook.xml").resolve(relative).normalize().getRawPath();
            if(part==null||!part.startsWith("/xl/worksheets/")||!part.endsWith(".xml")
                ||Arrays.asList(part.split("/")).contains(".."))
                throw invalid("Chemin de feuille Excel inattendu.");
            // ZIP entries are named with forward slashes on every operating system.
            return part.substring(1);
        } catch(IllegalArgumentException ex) {
            throw invalid("Chemin de feuille Excel inattendu.");
        }
    }

    private static int columnNumber(String col) {
        int n=0;for(int i=0;i<col.length();i++)n=n*26+col.charAt(i)-'A'+1;return n;
    }
    private static GradeLayout gradeLayout(Map<Integer,Map<String,Cell>> rows,int header) {
        List<GradeColumn> columns=new ArrayList<>();Set<String> codes=new HashSet<>();
        String observation=null,advice=null;
        List<String> keys=new ArrayList<>(rows.getOrDefault(header,Map.of()).keySet());
        keys.sort(Comparator.comparingInt(DigitizationFiles::columnNumber));
        for(String col:keys){
            if(columnNumber(col)<=4)continue;
            String code=normalized(value(rows,header,col));
            String label=clean(value(rows,header+1,col),200,"Libellé de note",false);
            if(code.isBlank()){
                if(!label.isBlank())throw invalid("Colonne de notes sans code officiel.");
                continue;
            }
            if(code.equals("obs")){if(observation!=null)throw invalid("Colonne observations en double.");observation=col;continue;}
            if(code.equals("cons")){if(advice!=null)throw invalid("Colonne conseils en double.");advice=col;continue;}
            if(!code.matches("[0-9]{1,3}"))throw invalid("Code de colonne de note non reconnu : "+code);
            if(code.length()==1)code="0"+code;
            if(!codes.add(code))throw invalid("Code de note répété dans une feuille.");
            Matcher maximum=Pattern.compile("/\\s*([0-9]{1,3})(?:\\s*$)").matcher(label);
            if(!maximum.find())throw invalid("Barème absent du libellé de note : "+label);
            int max=Integer.parseInt(maximum.group(1));
            if(max<1||max>100)throw invalid("Barème de note invalide.");
            columns.add(new GradeColumn(col,code,label,columns.size()+1,BigDecimal.valueOf(max)));
        }
        if(columns.isEmpty()||columns.size()>20)throw invalid("Aucune colonne de note officielle, ou trop de colonnes.");
        return new GradeLayout(List.copyOf(columns),observation,advice);
    }
    private static GradeComponent component(Cell cell,GradeColumn col) {
        if(cell.formula())throw invalid("Formule non autorisée dans une note officielle. Utilisez les valeurs enregistrées.");
        String text=cell.value().strip();String key=normalized(text);BigDecimal numeric=null;
        GradeStatus status;
        if(text.isEmpty())status=GradeStatus.MISSING;
        else if(Set.of("غائب","غياب","غ","abs","absent","absente").contains(key))status=GradeStatus.ABSENT;
        else if(Set.of("معفى","معفي","إعفاء","اعفاء","dispense","dispensé","dispensée","disp","exempt").contains(key))status=GradeStatus.EXEMPT;
        else {
            if(text.length()>40||!text.matches("[0-9]+(?:[.,][0-9]+)?"))throw invalid("Valeur de note non reconnue (code "+col.code()+").");
            try{numeric=new BigDecimal(text.replace(',','.')).stripTrailingZeros();}
            catch(NumberFormatException ex){throw invalid("Note numérique invalide.");}
            if(numeric.signum()<0||numeric.compareTo(col.maxScore())>0||numeric.scale()>15)
                throw invalid("Note hors barème ou précision invalide (code "+col.code()+").");
            status=GradeStatus.GRADED;
        }
        return new GradeComponent(col.code(),col.label(),col.order(),col.maxScore(),numeric,status);
    }
    private static String gradeText(Map<Integer,Map<String,Cell>> rows,int row,String col,String label){
        if(col==null)return null;String text=clean(value(rows,row,col),2000,label,false);return text.isBlank()?null:text;
    }

    private static Parsed xlsx(byte[] bytes,List<OfficialGradeRow> officialGrades) {
        try {
            var parts=unzip(bytes);
            // Do not execute macros or accept macro-capable packages.
            if(parts.keySet().stream().anyMatch(p->p.toLowerCase(Locale.ROOT).endsWith("vbaproject.bin")))
                throw invalid("Les classeurs avec macros sont refusés.");
            var workbook=xml(parts,"xl/workbook.xml");
            var rels=xml(parts,"xl/_rels/workbook.xml.rels");
            Map<String,String> paths=new HashMap<>();
            for(Element r:elements(rels,"Relationship")) {
                if(!r.getAttribute("Type").endsWith("/worksheet"))continue;
                if("External".equalsIgnoreCase(r.getAttribute("TargetMode")))throw invalid("Feuille externe interdite.");
                String path=worksheetPath(r.getAttribute("Target"));
                paths.put(r.getAttribute("Id"),path);
            }
            List<String> shared=new ArrayList<>();
            if(parts.containsKey("xl/sharedStrings.xml"))
                for(Element e:elements(xml(parts,"xl/sharedStrings.xml"),"si"))shared.add(richText(e));
            Map<String,Group> groups=new LinkedHashMap<>();
            Map<String,Pupil> students=new LinkedHashMap<>();
            Map<String,SheetRef> refs=new LinkedHashMap<>();
            Map<String,String> codeKeys=new HashMap<>();
            List<String> warnings=new ArrayList<>();
            Integer startYear=null;
            List<Element> sheets=elements(workbook,"sheet");
            if(sheets.size()>100)throw invalid("Maximum 100 feuilles.");
            for(Element sh:sheets) {
                String name=clean(sh.getAttribute("name"),100,"Feuille",true);
                String rid=sh.getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships","id");
                if(!paths.containsKey(rid))throw invalid("Relation de feuille manquante.");
                var rows=cells(xml(parts,paths.get(rid)),shared);
                if(rows.values().stream().flatMap(m->m.values().stream()).allMatch(c->c.value().isBlank()&&!c.formula()))continue;
                try {
                    int header=-1;
                    for(int i=1;i<=30;i++) {
                        if(normalized(value(rows,i,"A")).equals("matricule")&&normalized(value(rows,i,"B")).equals("nom")
                            &&normalized(value(rows,i,"C")).equals("prenom")&&normalized(value(rows,i,"D")).equals("date_n")){header=i;break;}
                    }
                    if(header<3)throw invalid("En-tête officiel matricule / nom / prenom / date_n introuvable.");
                    String heading=clean(value(rows,header-2,"A"),600,"Entête officiel",true);
                    Matcher m=TITLE.matcher(heading);
                    if(!m.find())throw invalid("Année, classe ou matière introuvable dans l'entête officiel.");
                    int year=Integer.parseInt(m.group(1)),end=Integer.parseInt(m.group(2));
                    if(end!=year+1||startYear!=null&&year!=startYear)throw invalid("Années scolaires contradictoires.");
                    startYear=year;
                    String classCode=clean(value(rows,header-1,"A"),40,"Code classe",true);
                    String termCode=clean(value(rows,header-1,"B"),10,"Code trimestre",true);
                    if(!termCode.matches(year+"[123]"))throw invalid("Code trimestre inattendu.");
                    int term=termCode.charAt(termCode.length()-1)-'0';
                    String subjectCode=clean(value(rows,header-1,"C"),40,"Code matière",true);
                    Group g=new Group(clean(m.group(3),200,"Classe",true),null,classCode);
                    Group old=groups.putIfAbsent(g.key(),g);
                    if(old!=null&&!old.code().equals(g.code()))throw invalid("Codes officiels contradictoires pour une classe.");
                    String oldKey=codeKeys.putIfAbsent(g.code(),g.key());
                    if(oldKey!=null&&!oldKey.equals(g.key()))throw invalid("Un code classe correspond à plusieurs libellés.");
                    SheetRef ref=new SheetRef(g,term,subjectCode,clean(m.group(4),200,"Matière",true));
                    SheetRef oldRef=refs.putIfAbsent(g.key()+"|"+term+"|"+subjectCode,ref);
                    if(oldRef!=null&&!normalized(oldRef.subjectLabel()).equals(normalized(ref.subjectLabel())))throw invalid("Matières contradictoires pour un même code.");
                    GradeLayout layout=null;
                    if(officialGrades!=null){
                        if(oldRef!=null)throw invalid("Même matière, classe et trimestre répétés dans le fichier de notes.");
                        layout=gradeLayout(rows,header);
                    }
                    int count=0;Set<String> seenOnSheet=new HashSet<>();
                    for(var row:rows.entrySet()) {
                        int n=row.getKey();if(n<=header+1)continue;
                        String id=value(rows,n,"A"),last=value(rows,n,"B"),first=value(rows,n,"C");
                        if(id.isBlank()&&last.isBlank()&&first.isBlank())continue;
                        Pupil p=new Pupil(g,clean(last,100,"Nom",true),clean(first,100,"Prénom",true),
                            stableNumber(cell(rows,n,"A"),warnings),birth(cell(rows,n,"D")));
                        if(!seenOnSheet.add(p.number()))throw invalid("Matricule répété dans une même feuille.");
                        Pupil existing=students.putIfAbsent(p.number(),p);
                        if(existing!=null&&(!existing.group().key().equals(g.key())||!existing.nameKey().equals(p.nameKey())
                            ||!Objects.equals(existing.birthDate(),p.birthDate())))throw invalid("Matricule en conflit entre plusieurs feuilles.");
                        if(layout!=null){
                            // Refuse non-empty cells in undeclared grade columns rather than silently dropping a mark.
                            Set<String> allowed=new HashSet<>();
                            for(var col:layout.columns())allowed.add(col.column());
                            if(layout.observation()!=null)allowed.add(layout.observation());
                            if(layout.advice()!=null)allowed.add(layout.advice());
                            for(var entry:row.getValue().entrySet())if(columnNumber(entry.getKey())>4
                                &&!allowed.contains(entry.getKey())&&(!entry.getValue().value().isBlank()||entry.getValue().formula()))
                                throw invalid("Valeur dans une colonne de note non déclarée.");
                            List<GradeComponent> components=new ArrayList<>();
                            for(var col:layout.columns())components.add(component(cell(rows,n,col.column()),col));
                            officialGrades.add(new OfficialGradeRow(p,ref,List.copyOf(components),
                                gradeText(rows,n,layout.observation(),"Appréciation"),gradeText(rows,n,layout.advice(),"Conseil")));
                            if(officialGrades.size()>2000)throw invalid("Maximum 2 000 lignes élève/matière par fichier de notes.");
                        }
                        count++;
                    }
                    if(count==0)throw invalid("Aucun élève dans la feuille.");
                } catch(IllegalArgumentException ex) {throw invalid("Feuille « "+name+" » : "+ex.getMessage());}
            }
            if(students.isEmpty()||startYear==null)throw invalid("Aucune feuille officielle reconnue.");
            if(students.size()>MAX_ROWS)throw invalid("Trop d'élèves dans le fichier.");
            return new Parsed("XLSX",startYear,List.copyOf(groups.values()),List.copyOf(students.values()),List.copyOf(refs.values()),List.copyOf(warnings));
        } catch(IllegalArgumentException e){throw e;}
        catch(Exception e){throw invalid("Impossible de lire ce classeur XLSX. Utilisez un fichier officiel non modifié.");}
    }
}
