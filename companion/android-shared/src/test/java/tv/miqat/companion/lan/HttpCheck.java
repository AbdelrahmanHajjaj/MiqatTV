package tv.miqat.companion.lan;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class HttpCheck {
    static Http.Request read(String request)throws Exception{return Http.read(new ByteArrayInputStream(request.getBytes(StandardCharsets.UTF_8)),64);}
    static void denied(String request)throws Exception{try{read(request);}catch(IOException expected){return;}throw new AssertionError("Accepted invalid HTTP");}
    public static void main(String[] args)throws Exception {
        String get="GET /v1/settings HTTP/1.1\r\nHost: localhost\r\n\r\n";
        Http.Request discovery=read(get);
        if(!discovery.path.equals("/v1/settings")||discovery.routeVersion!=1||!discovery.action.equals("settings"))throw new AssertionError();
        String post="POST /v2/pair HTTP/1.1\r\nHost: localhost\r\nMiQaT-Protocol: 2\r\nContent-Type: application/json\r\nContent-Length: ";
        Http.Request pair=read(post+"2\r\n\r\n{}");
        if(!pair.body.equals("{}")||pair.routeVersion!=2||!"2".equals(pair.headers.get("miqat-protocol")))throw new AssertionError();
        String recording="POST /v2/adhan-default HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/octet-stream\r\nContent-Length: ";
        for(String route:new String[]{"/v1/","/v2/","/v999/"}) {
            Http.Request upload=read(recording.replace("/v2/",route)+"1024\r\n\r\n");
            if(upload.recordingLength!=1024||upload.recording==null||!upload.action.equals("adhan-default"))
                throw new AssertionError("Recording body was not deferred");
        }
        for(String route:new String[]{"/v0/","/v01/","/v1000/","/v+2/"})denied(get.replace("/v1/",route));
        denied(recording+(Http.MAX_RECORDING_BYTES+1)+"\r\n\r\n");
        denied(recording.replace("/v2/adhan-default","/v2/settings")+"32\r\n\r\n");
        denied(get.replace("\r\n","\n"));denied(get.replace("/v1/settings","https://host/v1/settings"));
        denied(get.replace("/v1/settings","/v1/settings?secret=a"));denied(get.replace("Host: localhost\r\n",""));
        denied(get.replace("Host: localhost","Host: localhost\r\nOrigin: https://attacker"));
        denied(get.replace("Host: localhost","Host: a\r\nhost: b"));
        denied(post+"2\r\nmiqat-protocol: 3\r\n\r\n{}");
        denied(post+"2\r\nTransfer-Encoding: chunked\r\n\r\n{}");
        denied(post+"-1\r\n\r\n{}");denied(post+"65\r\n\r\n{}");denied(post+"999999999999999999\r\n\r\n{}");
        denied(post+"3\r\n\r\n{}");denied(post+"2\r\nContent-Length: 2\r\n\r\n{}");
        denied(post.replace("application/json","text/plain")+"2\r\n\r\n{}");
        denied(get.replace("Host: localhost","Host: localhost\r\nX: "+"a".repeat(8192)));
        byte[] invalid=(post+"1\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
        byte[] bytes=java.util.Arrays.copyOf(invalid,invalid.length+1);bytes[invalid.length]=(byte)0xff;
        try{Http.read(new ByteArrayInputStream(bytes),64);throw new AssertionError();}catch(IOException expected){}
        System.out.println("PASS: bounded versioned HTTP framing, deferred audio, duplicate headers, browser rejection and strict UTF-8");
    }
}
