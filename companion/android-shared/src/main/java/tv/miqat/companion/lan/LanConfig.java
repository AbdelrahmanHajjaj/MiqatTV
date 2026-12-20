package tv.miqat.companion.lan;

import android.content.Context;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

public final class LanConfig {
    public final int version,qrVersion,port,maxPhones,maxBodyBytes,maxResponseBytes,timeoutMillis,maxQrBytes;
    public final long pairWindowMillis;
    public final java.util.Set<String> commands=new java.util.LinkedHashSet<>();
    public LanConfig(Context context)throws Exception {
        this(read(context));
    }
    public static JSONObject read(Context context)throws Exception {
        try(InputStream in=context.getAssets().open("lan.json")){
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[1024];int count;
            while((count=in.read(buffer))!=-1){if(bytes.size()+count>4096)throw new IllegalStateException("LAN configuration too large");bytes.write(buffer,0,count);}
            return Json.read(new String(bytes.toByteArray(),StandardCharsets.UTF_8));
        }
    }
    public LanConfig(JSONObject value)throws org.json.JSONException {
        version=value.getInt("version");qrVersion=value.getInt("qrVersion");port=value.getInt("port");maxPhones=value.getInt("maxPhones");
        org.json.JSONArray offered=value.getJSONArray("commands");
        addCommands(offered);
        if(value.has("androidCommands"))addCommands(value.getJSONArray("androidCommands"));
        maxBodyBytes=value.getInt("maxBodyBytes");maxResponseBytes=value.getInt("maxResponseBytes");
        timeoutMillis=value.getInt("timeoutMillis");maxQrBytes=value.getInt("maxQrBytes");pairWindowMillis=value.getLong("pairWindowMillis");
        if((version!=1 && version!=2) || qrVersion!=4 || port<1024 || port>65535 || maxPhones<1 || maxPhones>32 || maxBodyBytes<1 || maxBodyBytes>65536 ||
            maxResponseBytes<maxBodyBytes || maxResponseBytes>2097152 || timeoutMillis<1000 || timeoutMillis>10000 ||
            maxQrBytes<256 || maxQrBytes>4096 || pairWindowMillis<1000 || pairWindowMillis>300000)throw new IllegalStateException("Invalid LAN configuration");
    }
    private void addCommands(org.json.JSONArray offered)throws org.json.JSONException {
        for(int i=0;i<offered.length();i++){String id=offered.getString(i);if(!validCommandId(id)||!commands.add(id)||commands.size()>16)throw new IllegalStateException("Invalid remote commands");}
    }
    public boolean acceptsCommand(String id,String value) {
        return commands.contains(id) && value.length()<=2048 && (id.equals("device.inputs") || value.isEmpty());
    }
    public static boolean validCommandId(String id) { return id.matches("[a-z]+\\.[a-z-]+"); }
}
