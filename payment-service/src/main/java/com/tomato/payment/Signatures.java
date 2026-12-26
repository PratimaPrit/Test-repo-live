package com.tomato.payment;

import com.tomato.common.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

public final class Signatures {
 private Signatures(){}
 public static byte[] hmac(String secret,byte[] bytes){try{var mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));return mac.doFinal(bytes);}catch(Exception e){throw new IllegalStateException("HMAC configuration failed",e);}}
 private static byte[] message(String prefix,byte[] body){var a=prefix.getBytes(StandardCharsets.UTF_8);var result=Arrays.copyOf(a,a.length+body.length);System.arraycopy(body,0,result,a.length,body.length);return result;}
 public static void evaluation(String header,byte[] body,String secret,long now){
  try{String[] p=header.split(",");if(p.length!=2||!p[0].startsWith("t=")||!p[1].startsWith("v1="))throw new IllegalArgumentException();String t=p[0].substring(2);long ts=Long.parseLong(t);if(ts<now-300||ts>now+300)throw new IllegalArgumentException();if(!MessageDigest.isEqual(hmac(secret,message(t+".",body)),HexFormat.of().parseHex(p[1].substring(3))))throw new IllegalArgumentException();}
  catch(Exception e){throw new ApiException(401,"INVALID_SIGNATURE","Invalid or expired webhook signature.");}
 }
 public static void cashfree(String timestamp,String signature,byte[] body,String secret,long nowMillis){
  // Cashfree can retry an authentic delivery after several minutes. Its signed
  // timestamp is part of the MAC; durable event dedupe handles delayed replay.
  try{Long.parseLong(timestamp);if(!MessageDigest.isEqual(hmac(secret,message(timestamp,body)),Base64.getDecoder().decode(signature)))throw new IllegalArgumentException();}
  catch(Exception e){throw new ApiException(401,"INVALID_SIGNATURE","Invalid or expired webhook signature.");}
 }
}
