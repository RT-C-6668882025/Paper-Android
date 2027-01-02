package studio.paper.workspace;
// Adapted from word-dictation/native/AiConnectionService.java

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** User-enabled remote command session, independent of the Activity and WebView. */
public class AiConnectionService extends Service {
    public interface Observer { void event(JSONObject value); }
    public static volatile Observer observer;
    private static volatile AiConnectionService current;
    private volatile boolean imageTools;
    private final AtomicBoolean refreshTools=new AtomicBoolean();
    static boolean supportsImages(){AiConnectionService s=current;return s!=null&&s.running.get()&&s.imageTools;}
    static volatile String phase="connecting", lastAction="";
    static volatile long acknowledged,actionTime;
    static void forget(){phase="connecting";acknowledged=actionTime=0;lastAction="";}
    static volatile String status="未连接";
    final BookLink books = new BookLink();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile String owner, url, token;
    private volatile AtomicBoolean running = new AtomicBoolean(false);
    private volatile HttpURLConnection activeConnection;
    private static final int NOTIFICATION = 18766;
    private static final String CHANNEL = "paper_ai_connection";

    private final Object signal=new Object();
    private boolean pending;
    private final android.net.ConnectivityManager.NetworkCallback network=new android.net.ConnectivityManager.NetworkCallback(){
        @Override public void onAvailable(android.net.Network n){wake();}
        @Override public void onLost(android.net.Network n){
            if(current==AiConnectionService.this&&running.get()&&"ready".equals(phase)){
                state("reconnecting","网络已断开，正在重连");wake();
            }
        }
    };
    private void wake(){synchronized(signal){pending=true;signal.notifyAll();}}
    private void pause(long millis)throws InterruptedException{
        synchronized(signal){if(!pending)signal.wait(millis);pending=false;}
    }
    static volatile boolean awaiting;
    static boolean resumeConnection(){
        AiConnectionService s=current;
        if(s==null||!s.running.get())return false;
        if(!s.imageTools||SystemClock.elapsedRealtime()-acknowledged>=20000)s.refreshTools.set(true);
        s.wake();return true;
    }
    Home awaitApprovalScreen(Mcp.Library library)throws InterruptedException{
        if(BookLink.visible!=null)return BookLink.visible;
        if(current!=this||!running.get()||!getSystemService(NotificationManager.class).areNotificationsEnabled())return null;
        long deadline=SystemClock.elapsedRealtime()+12000;
        awaiting=true;
        try{
            state("working","有编辑请求待确认，点此返回 Paper");
            while(current==this&&running.get()&&!library.revoked&&SystemClock.elapsedRealtime()<deadline){
                Home h=BookLink.visible;
                if(h!=null)return h;
                Thread.sleep(150);
            }
            return null;
        }finally{awaiting=false;}
    }
    static boolean retry(){
        AiConnectionService s=current;
        if(s==null||!s.running.get())return false;
        s.refreshTools.set(true);s.wake();return true;
    }
    static void resetGrants(){RecognitionRequest.clear();if(current!=null)current.books.clear();}
    public static void stopOwner(String owner) {
        AiConnectionService s = current;
        if (s != null && owner.equals(s.owner)) s.stopSelf();
    }
    @Override public void onCreate() {
        super.onCreate(); current = this;
        try{getSystemService(android.net.ConnectivityManager.class).registerDefaultNetworkCallback(network);}catch(RuntimeException ignored){}
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(getApplicationContext());
        PaperEditor.Renderer.resources=getAssets(); PaperRegions.assets=getAssets();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "AI 连接", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("后台接收 AI 指令及显示连接状态");
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }
    private Notification notification(String text) {
        Intent open = new Intent(this, Home.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent action = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return builder.setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("Paper · AI 连接")
            .setContentText(text).setContentIntent(action).setOngoing(true).setOnlyAlertOnce(true).build();
    }
    private void state(String state, String text) {
        phase=state;status=text;
        getSystemService(NotificationManager.class).notify(NOTIFICATION, notification(text));
        JSONObject event = new JSONObject();
        try { event.put("type", "state").put("owner", owner).put("state", state).put("message", text); } catch (JSONException ignored) {}
        emit(event);
    }
    private void emit(JSONObject event) {
        main.post(() -> { Observer receiver = observer; if (receiver != null) receiver.event(event); });
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        String nextOwner = intent.getStringExtra("owner"), nextUrl = intent.getStringExtra("url"), nextToken = intent.getStringExtra("token");
        if (nextOwner == null || nextUrl == null || nextToken == null || !nextUrl.startsWith("https://")) { stopSelf(); return START_NOT_STICKY; }
        if (running.get() && nextOwner.equals(owner) && nextUrl.equals(url) && nextToken.equals(token)) {
            if(!imageTools)retry();
            return START_REDELIVER_INTENT;
        }
        running.set(false); wake(); disconnect();
        imageTools=false;RecognitionRequest.endSession();
        owner = nextOwner; url = nextUrl; token = nextToken; AtomicBoolean session = new AtomicBoolean(true); running = session;
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION, notification("正在连接"), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(NOTIFICATION, notification("正在连接"));
        state("connecting","正在连接"); worker.submit(() -> loop(session, nextOwner, nextUrl, nextToken)); return START_REDELIVER_INTENT;
    }
    private void sessionState(AtomicBoolean session, String value, String text) { if (running == session && session.get()) state(value, text); }
    private void loop(AtomicBoolean session, String sessionOwner, String base, String secret) {
        JSONObject outbox = null; int failures = 0;
        boolean synced=false;
        PowerManager.WakeLock lock = ((PowerManager)getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Paper:AiSession");
        lock.setReferenceCounted(false);
        try { while (session.get()) {
            lock.acquire(60000);
            try {
                if (outbox != null) { boolean ok=deliver(base,secret,outbox); outbox = null;lastAction=ok?"回执已补交":"请核对文档";actionTime=SystemClock.elapsedRealtime(); }
                if(refreshTools.getAndSet(false))synced=false;
                if(!synced){
                    try{
                        JSONArray catalog=BookLink.tools(new File(getFilesDir(),"composer"));
                        try{request(base,secret,"/device/tools",new JSONObject().put("tools",catalog));if(session.get())imageTools=true;}
                        catch(Rejected rejected){
                            if(rejected.code!=400)throw rejected;
                            if(session.get())imageTools=false;
                            request(base,secret,"/device/tools",new JSONObject().put("tools",BookLink.basicTools(catalog)));
                        }
                        synced=true;
                    }catch(Unauthorized denied){throw denied;}
                    catch(Rejected unsupported){if(session.get())imageTools=false;synced=true;}
                    catch(Exception transientError){android.util.Log.w("Paper","Tool refresh deferred");}
                }
                JSONArray rows = new JSONArray(request(base, secret, "/device/poll", null));
                if (!session.get()) break;
                acknowledged=SystemClock.elapsedRealtime(); failures = 0; sessionState(session, "ready", "已就绪 · 切换应用后仍可接收指令");
                for (int i = 0; i < rows.length() && session.get(); i++) {
                    JSONObject row = rows.getJSONObject(i); String id = row.getString("id");
                    sessionState(session, "working", "AI 正在处理请求");
                    AiLog.phase="处理中";AiLog.active=AiLog.label(row.optString("name"));
                    JSONObject transaction;
                    try { transaction = books.execute(this, row); }
                    catch (Exception error) { transaction = new JSONObject().put("response", new JSONObject().put("error", "保存状态未确认，请用原指令编号查询或重试").put("data_changed", true)).put("changed", false); }
                    JSONObject response = transaction.getJSONObject("response"); response.put("id", id); outbox = RecognitionRequest.handles(row.optString("name")) ? null : response;
                    JSONObject event = new JSONObject().put("type", "completed").put("owner", sessionOwner).put("request", row).put("response", response);
                    if (transaction.optBoolean("changed")) BookLink.refresh();
                    if(!session.get())break;
                    JSONObject result=response.optJSONObject("result");
                    if(result!=null&&result.has("image_base64")&&"read_recognition_image".equals(row.optString("name"))&&!RecognitionRequest.canSend(result))
                        response=new JSONObject().put("id",id).put("error","临时共享已结束");
                    // Always deliver once. Only ordinary replies may be retried from the outbox.
                    boolean accepted;
                    try{accepted=deliver(base,secret,response);}
                    catch(Exception e){AiLog.record(this,row,"回执未确认，请核对结果");throw e;}
                    finally{AiLog.active="";}
                    outbox=null;
                    String outcome=result==null?"":result.optString("status");
                    String reason=response.optString("error","");
                    AiLog.record(this,row,!accepted?"回执未确认":response.has("error")?
                      (reason.contains("权限")?"权限不足或未确认":reason.contains("expired")?"共享已失效":"请求失败，请检查参数"):
                      "conflict".equals(outcome)?"版本冲突":"failed".equals(outcome)?"操作失败":"awaiting_user_review".equals(outcome)?"等待校对":"已完成");
                    if(session.get()){
                        lastAction=!accepted?"回执未确认，请核对文档":response.has("error")?"AI 操作未完成":transaction.optBoolean("changed")?"AI 已更新文档":"AI 已处理请求";
                        actionTime=SystemClock.elapsedRealtime();
                        if(!RecognitionRequest.handles(row.optString("name")))emit(event);
                    }
                }
                // The relay currently waits one second; keep idle polling below one request per second.
                if (rows.length() == 0) pause(4000);
            } catch (Unauthorized e) { if (!session.get()) break; sessionState(session, "revoked", "配对已失效，请打开应用处理"); session.set(false); main.post(() -> { if (running == session) stopSelf(); }); }
            catch (Exception e) {
                if (!session.get()) break;
                sessionState(session, "reconnecting", "连接中断，正在重连");
                try { pause(Math.min(15000, 1000L << Math.min(failures++, 4))); } catch (InterruptedException interrupted) { break; }
            }
        } } finally { if (lock.isHeld()) lock.release(); }
    }
    private boolean deliver(String base,String secret,JSONObject response)throws Exception{
        JSONObject payload=response;
        if(ReceiptPolicy.oversized(response.toString().getBytes(StandardCharsets.UTF_8).length))
            payload=new JSONObject().put("id",response.getString("id")).put("error","回执超过 1 MiB，请缩小读取范围。写入请先核对文档");
        try{request(base,secret,"/device/result",payload);}
        catch(Rejected e){
            if(e.code==404)return false; // Operation expired at relay. Never execute it again here.
            try{request(base,secret,"/device/result",new JSONObject().put("id",response.getString("id")).put("error","中继拒绝回执，请核对文档"));}
            catch(Rejected permanent){sessionError();}
            return false;
        }
        return payload==response;
    }
    private void sessionError(){state("error","回执未确认，请核对文档");}
    private static final class Rejected extends IOException {final int code;Rejected(int code){this.code=code;}}
    protected String request(String base, String secret, String path, JSONObject body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection)new URL(base + path).openConnection(); activeConnection = connection;
        try {
            connection.setConnectTimeout(5000); connection.setReadTimeout(10000); connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Authorization", "Bearer " + secret);
            if (body != null) {
                connection.setRequestMethod("POST"); connection.setRequestProperty("Content-Type", "application/json"); connection.setDoOutput(true);
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8); connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = connection.getOutputStream()) { out.write(bytes); }
            }
            int status = connection.getResponseCode(); if (status == 401) throw new Unauthorized(); if(body!=null&&ReceiptPolicy.rejected(status))throw new Rejected(status); if (status < 200 || status >= 300) throw new IOException("HTTP " + status);
            try (InputStream in = connection.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096]; int count;
                while ((count = in.read(buffer)) != -1) { if (out.size() + count > 4 * 1024 * 1024) throw new IOException("Response too large"); out.write(buffer, 0, count); }
                return out.toString("UTF-8");
            }
        } finally { connection.disconnect(); if (activeConnection == connection) activeConnection = null; }
    }
    private void disconnect() { HttpURLConnection connection = activeConnection; if (connection != null) connection.disconnect(); }
    @Override public void onTimeout(int startId, int foregroundServiceType) { state("reconnecting", "后台时限已到，打开应用可恢复连接"); stopSelf(); }
    @Override public void onTaskRemoved(Intent rootIntent) { stopSelf(); }
    @Override public void onDestroy() {
        try{getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(network);}catch(RuntimeException ignored){}
        AiLog.active="";RecognitionRequest.endSession();books.clear();running.set(false);wake(); disconnect(); worker.shutdownNow();
        if (current == this) {current = null;acknowledged=0;if(!status.contains("失效")){phase="reconnecting";status="未连接";}}
        stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
    private static final class Unauthorized extends IOException {}
}
