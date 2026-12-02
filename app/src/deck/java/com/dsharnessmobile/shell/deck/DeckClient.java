package com.dsharnessmobile.shell.deck;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

final class DeckClient implements AutoCloseable {
    static final class ProviderUnavailableException extends IOException {
        ProviderUnavailableException() { super("无法连接 DroidDeck 控制接口"); }
    }
    private static final Uri DD = Uri.parse("content://com.droiddeck.launcher.agent");
    private final Context context;
    private ContentProviderClient provider;
    DeckClient(Context context) { this.context = context.getApplicationContext(); }
    public void close() { if (provider != null) { provider.close(); provider = null; } }
    JSONObject call(String method, JSONObject req) throws Exception {
        Bundle args = new Bundle();
        if (req != null) args.putString("request", Base64.encodeToString(req.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
        if (provider == null) provider = context.getContentResolver().acquireContentProviderClient(DD);
        if (provider == null) throw new ProviderUnavailableException();
        Bundle answer = provider.call(method, null, args);
        if (answer == null || answer.getString("json") == null) throw new StartupFailure(StartupCheck.PROTOCOL, method + ": missing JSON");
        JSONObject result;
        try { result = new JSONObject(answer.getString("json")); }
        catch (JSONException e) { throw new StartupFailure(StartupCheck.PROTOCOL, method + ": invalid JSON"); }
        if (!(result.opt("ok") instanceof Boolean)) throw new StartupFailure(StartupCheck.PROTOCOL, method + ": missing ok");
        if (!result.optBoolean("ok")) {
            JSONObject err = result.optJSONObject("error");
            throw new IOException(err == null ? "DroidDeck 拒绝请求" : err.optString("code")+" "+err.optString("message"));
        }
        return result;
    }
    private String asset(String name) throws IOException {
        try (InputStream in = context.getAssets().open(name); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[4096];
            int n;
            while ((n=in.read(b)) != -1) out.write(b,0,n);
            return out.toString("UTF-8");
        }
    }
    String phase() throws Exception {
        JSONObject s = call("state",null).optJSONObject("session");
        return s == null ? "无会话" : s.optString("phase","未知")+" "+s.optString("mode","");
    }
    private String toolEndpoint() throws StartupFailure {
        try { return DeckDisplayTools.INSTANCE.start(context).toString(); }
        catch (Exception e) { throw new StartupFailure(StartupCheck.PAIRING, e.getClass().getSimpleName()); }
    }
    JSONObject execute(String action) throws Exception {
        String command = "set -eu\n"
            + "umask 077\nmkdir -p /root/.local/state/dsh-deck-client\n"
            + "for node in /opt/node-*/bin/node; do\n"
            + " if [ -x \"$node\" ] && [ \"$node\" -ef /usr/local/bin/node ]; then\n"
            + "  exec /usr/bin/flock --conflict-exit-code 75 --timeout 5 --close /root/.local/state/dsh-deck-client/control.lock \"$node\" -e \"$(cat)\" \"$node\" \"$1\"\n"
            + " fi\ndone\necho '找不到当前安装的 DSH Node' >&2\nexit 72";
        JSONArray argv = new JSONArray().put("/usr/bin/bash").put("-c").put(command).put("dsh-check").put(action);
        JSONObject env = new JSONObject().put("HOME","/root").put("DSH_HOME","/root/.dsh")
            .put("PATH","/usr/local/bin:/usr/bin:/bin").put("TMPDIR","/tmp").put("LANG","C.UTF-8");
        {
            String storage = Environment.getExternalStorageDirectory().getAbsolutePath();
            String data = context.getPackageManager().getApplicationInfo("com.droiddeck.launcher",0).dataDir;
            String shm = new File(data,"no_backup/guest-runtime/shm").getPath();
            env.put("DDNATV_BINDS",storage+":"+storage+"|"+storage+":/root/Storage|"+shm+":/dev/shm");
        }
        String script = asset("deck-engine.js");
        if ("start".equals(action)) {
            script = "const displayEndpoint = "+toolEndpoint()+";\n" + "const reportSources = JSON.parse(require('node:zlib').gunzipSync(Buffer.from("+JSONObject.quote(asset("deck-report-modules.gz.b64"))+",'base64')));\nconst reportPlugin = "+JSONObject.quote(asset("deck-work-reports.js"))+";\n" + "const displayToolSources = "+asset("deck-phone-tools.json")+";\nconst displayConnector = "+JSONObject.quote(asset("display-connector.js"))+";\n" + asset("install-environment-tab.cjs") + "\nconst settingsTabSource = " + JSONObject.quote(asset("environment-tab.js")) + ";\n" + script;
        }
        if ("pair".equals(action)) {
            script = "const displayEndpoint = "+toolEndpoint()+";\n" + script;
        }
        JSONObject res = call("native",new JSONObject().put("argv",argv).put("env",env).put("cwd","/root").put("stdin",script).put("timeout",55));
        if (res.optBoolean("timedOut")) throw new StartupFailure(StartupCheck.GUEST_TIMEOUT, "native: 55 s");
        if (res.optInt("exitCode",-1)!=0) {
            JSONObject err = res.optJSONObject("stderr");
            String msg = err == null ? "" : err.optString("text").replaceAll("token=[A-Za-z0-9_-]+","token=…");
            int code = res.optInt("exitCode",-1);
            StartupCheck check = code == 75 ? StartupCheck.LOCK :
                code == 72 ? StartupCheck.NODE : StartupCheck.GUEST;
            throw new StartupFailure(check, "guest exit "+res.optInt("exitCode")+" "+msg.substring(0, Math.min(350,msg.length())));
        }
        try {
            JSONObject report = new JSONObject(res.getJSONObject("stdout").getString("text").trim());
            if (report.has("error")) throw new StartupFailure(
                StartupCheck.Companion.fromWire(report.optString("errorCode"), StartupCheck.GUEST), report.optString("error"));
            return report;
        } catch (JSONException e) {
            throw new StartupFailure(StartupCheck.PROTOCOL, "native: invalid guest JSON");
        }
    }
}
