package tv.miqat.companion.lan;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class HttpCheck {
    static Http.Request read(String request)throws Exception{return Http.read(new ByteArrayInputStream(request.getBytes(StandardCharsets.UTF_8)),64);}
    static void denied(String request)throws Exception{try{read(request);}catch(IOException expected){return;}throw new AssertionError("Accepted invalid HTTP");}
    public static void main(String[] args)throws Exception {
        checkInventoryErrors();
        String get="GET /v1/settings HTTP/1.1\r\nHost: localhost\r\n\r\n";
        if(!read(get).path.equals("/v1/settings"))throw new AssertionError();
        Http.Request candidate=read(get.replace("/v1/","/v2/"));
        if(candidate.routeVersion!=2 || !candidate.action.equals("settings"))throw new AssertionError("Versioned route");
        for(String version:new String[]{"0","01","1000"})denied(get.replace("/v1/","/v"+version+"/"));
        String post="POST /v1/pair HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\nContent-Length: ";
        if(!read(post+"2\r\n\r\n{}").body.equals("{}"))throw new AssertionError();
        String recording="POST /v1/adhan-default HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/octet-stream\r\nContent-Length: ";
        Http.Request upload=read(recording+"1024\r\n\r\n");
        if(upload.recordingLength!=1024 || upload.recording==null)throw new AssertionError("Recording body was not deferred");
        denied(recording+(Http.MAX_RECORDING_BYTES+1)+"\r\n\r\n");
        denied(recording.replace("/v1/adhan-default","/v1/settings")+"32\r\n\r\n");
        denied(get.replace("\r\n","\n"));denied(get.replace("/v1/settings","https://host/v1/settings"));
        denied(get.replace("/v1/settings","/v1/settings?secret=a"));denied(get.replace("Host: localhost\r\n",""));
        denied(get.replace("Host: localhost","Host: localhost\r\nOrigin: https://attacker"));
        denied(get.replace("Host: localhost","Host: a\r\nhost: b"));
        denied(post+"2\r\nTransfer-Encoding: chunked\r\n\r\n{}");
        denied(post+"-1\r\n\r\n{}");denied(post+"65\r\n\r\n{}");denied(post+"999999999999999999\r\n\r\n{}");
        denied(post+"3\r\n\r\n{}");denied(post+"2\r\nContent-Length: 2\r\n\r\n{}");
        denied(post.replace("application/json","text/plain")+"2\r\n\r\n{}");
        denied(get.replace("Host: localhost","Host: localhost\r\nX: "+"a".repeat(8192)));
        byte[] invalid=(post+"1\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
        byte[] bytes=java.util.Arrays.copyOf(invalid,invalid.length+1);bytes[invalid.length]=(byte)0xff;
        try{Http.read(new ByteArrayInputStream(bytes),64);throw new AssertionError();}catch(IOException expected){}
        System.out.println("PASS: bounded HTTP framing and inventory errors, duplicate headers, browser rejection and strict UTF-8");
    }

    private static void checkInventoryErrors() throws IOException {
        long future = System.nanoTime() + java.util.concurrent.TimeUnit.MINUTES.toNanos(1);
        byte[] body = {123, 125};
        for (long length : new long[]{-1, 2}) {
            if (!Http.temporaryError(503, new ByteArrayInputStream(body), length, 2, future))
                throw new AssertionError("Bounded 503");
        }
        if (!Http.temporaryError(500, null, 0, 2, future)) throw new AssertionError("Empty 500");
        for (int status : new int[]{401, 403, 404, 409, 600})
            if (Http.temporaryError(status, null, 0, 2, future)) throw new AssertionError("HTTP " + status);
        reject(new ByteArrayInputStream(body), 3, 2, future);
        reject(new ByteArrayInputStream(body), -1, 1, future);
        reject(new ByteArrayInputStream(body), 3, 3, future);
        reject(null, -1, 2, future);
        reject(new java.io.InputStream() {
            @Override public int read() throws IOException { throw new java.net.SocketTimeoutException("Interrupted"); }
        }, 2, 2, future);
        reject(new ByteArrayInputStream(body), -1, 2, System.nanoTime());
        for (int limit : new int[]{1, 2}) {
            try {
                Http.readResponse(new ByteArrayInputStream(body), limit, System.nanoTime());
                throw new AssertionError("Expired read");
            } catch (IOException failure) {
                if ((failure instanceof java.net.SocketTimeoutException) != (limit == 2))
                    throw new AssertionError("Oversize takes precedence over timeout", failure);
            }
        }
    }

    private static void reject(java.io.InputStream stream, long length, int limit, long deadline) {
        try {
            if (Http.temporaryError(503, stream, length, limit, deadline))
                throw new AssertionError("Incomplete or oversized 503");
        } catch (IOException expected) {
            if (expected.getMessage() == null) throw new AssertionError(expected);
        }
    }
}
