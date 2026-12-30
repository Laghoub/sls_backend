package com.ecole.gestion_scolaire.accountactivation.service;

import com.ecole.gestion_scolaire.digitization.DigitizationFiles;
import jakarta.annotation.PreDestroy;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.stereotype.Service;

/** Same immediate public response whether a match exists or not; bounded asynchronous delivery. */
@Service
public class ParentActivationRequestService {
    public record Request(String method,String matricule,String lastNameAr,String firstNameAr,String birthDate){}
    public record Lookup(String matricule,String nameKey,LocalDate birthDate){}
    private final ParentActivationLookup lookup;
    private final ThreadPoolExecutor executor=new ThreadPoolExecutor(1,2,30,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(64),r->{Thread t=new Thread(r,"parent-activation");t.setDaemon(true);return t;},
        new ThreadPoolExecutor.AbortPolicy());
    private static final int WINDOW_SECONDS=600,MAX_KEYS=4096,MAX_PER_IP=30,MAX_GLOBAL=180;
    private long window=0;
    private int total=0;
    private final Map<String,Integer> byIp=new HashMap<>();
    private final Set<String> byRequest=new HashSet<>();
    public ParentActivationRequestService(ParentActivationLookup lookup){this.lookup=lookup;}
    @PreDestroy public void stop(){executor.shutdownNow();}
    public void submit(Request request,String remoteAddress){
        Lookup parsed=parse(request);
        if(parsed==null||!admit(remoteAddress,parsed))return;
        try{executor.execute(()->{try{lookup.process(parsed);}catch(RuntimeException ignored){/* no PII, no public distinction */}});}
        catch(RejectedExecutionException ignored){/* bounded queue, identical public response */}
    }
    synchronized boolean admit(String remoteAddress,Lookup parsed){
        long now=System.currentTimeMillis()/1000;
        if(window==0||now-window>=WINDOW_SECONDS){window=now;total=0;byIp.clear();byRequest.clear();}
        String ip=Objects.toString(remoteAddress,"unknown");
        if(ip.length()>128)ip="unknown";
        if(total>=MAX_GLOBAL||byIp.getOrDefault(ip,0)>=MAX_PER_IP||byIp.size()>=MAX_KEYS)return false;
        total++;byIp.merge(ip,1,Integer::sum);
        // Keep only an irreversible digest in the temporary limiter.
        String fingerprint=java.util.HexFormat.of().formatHex(digest(parsed.toString()));
        return byRequest.add(fingerprint);
    }
    private static byte[] digest(String value){
        try{return java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    static Lookup parse(Request r){
        if(r==null)return null;
        if("MATRICULE".equals(r.method())){
            if(r.matricule()==null||r.matricule().length()>40)return null;
            // Keep leading zeroes, accept Arabic-Indic decimal digits, never convert to a number.
            StringBuilder v=new StringBuilder();for(int cp:r.matricule().strip().codePoints().toArray()){
                if(Character.getType(cp)!=Character.DECIMAL_DIGIT_NUMBER)return null;
                int digit=Character.digit(cp,10);if(digit<0)return null;v.append(digit);
            }
            return v.length()>=6&&v.length()<=32?new Lookup(v.toString(),null,null):null;
        }
        if(!"IDENTITE".equals(r.method())||!arabicName(r.lastNameAr())||!arabicName(r.firstNameAr())||r.birthDate()==null||r.birthDate().length()!=10)return null;
        try{
            LocalDate date=LocalDate.parse(r.birthDate());if(date.isAfter(LocalDate.now())||date.isBefore(LocalDate.of(1900,1,1)))return null;
            String name=DigitizationFiles.normalized(r.lastNameAr())+"|"+DigitizationFiles.normalized(r.firstNameAr());
            return new Lookup(null,name,date);
        }catch(java.time.DateTimeException e){return null;}
    }
    private static boolean arabicName(String s){
        return s!=null&&s.length()<=100&&s.codePoints().anyMatch(cp->Character.isLetter(cp)&&Character.UnicodeScript.of(cp)==Character.UnicodeScript.ARABIC)
            &&s.codePoints().allMatch(cp->Character.UnicodeScript.of(cp)==Character.UnicodeScript.ARABIC||
                Character.isWhitespace(cp)||Character.getType(cp)==Character.NON_SPACING_MARK||cp=='-'||cp=='\u200c'||cp=='\u200d');
    }
}
