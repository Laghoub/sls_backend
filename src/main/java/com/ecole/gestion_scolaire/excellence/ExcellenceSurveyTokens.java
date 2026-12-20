package com.ecole.gestion_scolaire.excellence;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Short shared code plus short-lived, anonymous access tokens; signing key is not stored in the database. */
final class ExcellenceSurveyTokens {
    private static final String ALPHABET="ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM=new SecureRandom();
    private final byte[] signingKey=new byte[32];

    ExcellenceSurveyTokens(){RANDOM.nextBytes(signingKey);}
    static String newCode(){
        StringBuilder code=new StringBuilder(6);
        for(int i=0;i<6;i++)code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return code.toString();
    }
    static String normalizeCode(String input){
        if(input==null||input.length()>32)return "";
        String normalized=input.strip().toUpperCase(Locale.ROOT);
        return normalized.matches("[A-HJ-NP-Z2-9]{6}")?normalized:"";
    }
    private byte[] sign(String payload){
        try {
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingKey,"HmacSHA256"));
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        }catch(GeneralSecurityException ex){throw new IllegalStateException("Survey token signing failed",ex);}
    }
    String issue(long campaignId,UUID revision,Instant expiresAt){
        String payload=campaignId+":"+revision+":"+expiresAt.getEpochSecond()+":"+UUID.randomUUID();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8))
            +"."+Base64.getUrlEncoder().withoutPadding().encodeToString(sign(payload));
    }
    boolean valid(String token,long campaignId,UUID revision,Instant now){
        if(token==null||token.length()>256||token.isBlank())return false;
        try{
            String[] parts=token.split("\\.",-1);
            if(parts.length!=2)return false;
            String payload=new String(Base64.getUrlDecoder().decode(parts[0]),StandardCharsets.UTF_8);
            if(!MessageDigest.isEqual(sign(payload),Base64.getUrlDecoder().decode(parts[1])))return false;
            String[] fields=payload.split(":",-1);
            return fields.length==4&&Long.parseLong(fields[0])==campaignId
                &&UUID.fromString(fields[1]).equals(revision)&&now.getEpochSecond()<Long.parseLong(fields[2]);
        }catch(IllegalArgumentException ex){return false;}
    }
    // Process-local pseudonym for transient abuse prevention, never linked to a survey submission.
    String requesterKey(String remoteAddress){
        return HexFormat.of().formatHex(sign("rate-limit:"+(remoteAddress==null?"unknown":remoteAddress)));
    }
}
