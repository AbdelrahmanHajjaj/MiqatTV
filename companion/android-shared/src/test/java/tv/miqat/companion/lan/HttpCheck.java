package tv.miqat.companion.lan;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

public final class HttpCheck {
    static Http.Request read(String request)throws Exception{return Http.read(new ByteArrayInputStream(request.getBytes(StandardCharsets.UTF_8)),64);}
    static void denied(String request)throws Exception{try{read(request);}catch(IOException expected){return;}throw new AssertionError("Accepted invalid HTTP");}
    public static void main(String[] args)throws Exception {
        checkResponseLimits();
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
        System.out.println("PASS: bounded versioned HTTP framing, deferred audio, duplicate headers, browser rejection, strict UTF-8 and response deadlines");
    }

    private static boolean temporaryFailure(int status, byte[] body, long declared, int limit, long deadline) throws IOException {
        java.net.HttpURLConnection response = new java.net.HttpURLConnection(null) {
            @Override public long getContentLengthLong() { return declared; }
            @Override public java.io.InputStream getErrorStream() {
                return body == null ? null : new ByteArrayInputStream(body);
            }
            @Override public void connect() { throw new UnsupportedOperationException(); }
            @Override public boolean usingProxy() { return false; }
            @Override public void disconnect() { }
        };
        return Http.isTemporaryReadFailure(response, status, limit, deadline);
    }

    private static void rejectErrorResponse(byte[] body, long declared, int limit, long deadline) {
        try {
            temporaryFailure(503, body, declared, limit, deadline);
            throw new AssertionError("Accepted an oversized or incomplete TV error response");
        } catch (IOException rejected) {
            if (rejected.getMessage().isEmpty()) throw new AssertionError("Missing rejection context", rejected);
        }
    }

    private static void checkResponseLimits() throws IOException {
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
        long future = System.nanoTime() + TimeUnit.DAYS.toNanos(1);
        if (!Arrays.equals(body, Http.readResponse(new ByteArrayInputStream(body), body.length, future)))
            throw new AssertionError("Rejected an in-time response at the size limit");
        for (int status : new int[]{200, 401, 403, 404, 409})
            if (temporaryFailure(status, null, -1, body.length, future))
                throw new AssertionError("Allowed cached actions after HTTP " + status);
        for (long length : new long[]{-1, body.length})
            if (!temporaryFailure(503, body, length, body.length, future))
                throw new AssertionError("Rejected a bounded HTTP 503 response");
        if (!temporaryFailure(500, null, 0, body.length, future))
            throw new AssertionError("Rejected a zero-length HTTP 500 response");
        rejectErrorResponse(body, body.length + 1, body.length, future);
        rejectErrorResponse(body, -1, body.length - 1, future);
        rejectErrorResponse(body, body.length + 1, body.length + 1, future);
        rejectErrorResponse(null, -1, body.length, future);
        long expired = System.nanoTime();
        rejectErrorResponse(body, -1, body.length, expired);
        try {
            Http.readResponse(new ByteArrayInputStream(body), body.length, expired);
            throw new AssertionError("Accepted an expired response");
        } catch (SocketTimeoutException expected) {
            if (expected.getMessage().isEmpty()) throw new AssertionError("Missing timeout context");
        }
        for (long deadline : new long[]{future, expired}) {
            try {
                Http.readResponse(new ByteArrayInputStream(body), body.length - 1, deadline);
                throw new AssertionError("Accepted an oversized response");
            } catch (IOException rejected) {
                if (rejected instanceof SocketTimeoutException) throw new AssertionError("Retried an oversized response", rejected);
            }
        }
    }
}
