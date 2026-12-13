package com.japz.visionpro;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conservative device-label parsing. Never stores raw QR, verification codes or credentials. */
final class QrDevice {
    final String model,serial;
    private QrDevice(String m,String s){model=m;serial=s;}
    private static final Pattern MODEL=Pattern.compile("(?i)\\b(?:i?DS|CS|IPC|DHI|DH)-[A-Z0-9][A-Z0-9_/-]{2,63}\\b");
    private static final Pattern SHORT=Pattern.compile("(?i)(?:[A-Z][0-9]{8}|[0-9]{9})");
    private static final Pattern LABELED=Pattern.compile("(?i)(?:^|[\\s,;?&{])(?:serial(?:number|no)?|devicesn|sn)[\"']?\\s*[:=]\\s*[\"']?([A-Z0-9_/-]{9,128})(?![A-Z0-9_/-])");
    private static String shortSerial(String v){
        v=v.toUpperCase(Locale.ROOT);if(SHORT.matcher(v).matches())return v;
        if(v.length()>9&&v.matches("[A-Z0-9_/-]+")){String tail=v.substring(v.length()-9);if(SHORT.matcher(tail).matches())return tail;}
        return "";
    }
    static QrDevice parse(String raw){
        if(raw==null||raw.length()>4096)return new QrDevice("","");
        String model="",serial="";Matcher m=MODEL.matcher(raw);boolean modelFound=m.find();int modelEnd=modelFound?m.end():0;if(modelFound)model=m.group();
        Matcher label=LABELED.matcher(raw);if(label.find())serial=shortSerial(label.group(1));
        if(serial.isEmpty()){
            String plain=raw.trim();
            if(SHORT.matcher(plain).matches())serial=plain.toUpperCase(Locale.ROOT);
            else if(!model.isEmpty()){
                // Model followed by a separate serial field, e.g. printed label or QR.
                String rest=raw.substring(modelEnd).trim();
                Matcher next=Pattern.compile("^[\\s(,;:|]*([A-Za-z0-9_/-]{9,128})(?=$|[\\s),;|])").matcher(rest);
                if(next.find())serial=shortSerial(next.group(1));
            }
        }
        if(serial.isEmpty()&&!model.isEmpty()){
            // Labels often put model and serial on separate lines in either order.
            for(String line:raw.split("\\r?\\n")){String v=line.trim();if(SHORT.matcher(v).matches()){String candidate=v.toUpperCase(Locale.ROOT);if(!serial.isEmpty()&&!serial.equals(candidate)){serial="";break;}serial=candidate;}}
        }
        return new QrDevice(model,serial);
    }
    boolean matches(String reported){
        return !serial.isEmpty()&&reported!=null&&serial.equals(shortSerial(reported));
    }
}
