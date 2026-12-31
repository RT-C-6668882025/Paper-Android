package studio.paper.workspace;
import android.content.*;
import android.os.*;
import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;
import static studio.paper.workspace.Mcp.obj;
import static java.nio.charset.StandardCharsets.UTF_8;

final class BookLink {
 static volatile Home visible;
 static final String[] MODES={"私密","只读","每次编辑前询问","完全编辑"};
 static SharedPreferences grants(Context c){return c.getSharedPreferences("paper_ai_books",0);}
 static PaperModelClient.Credentials keys(Context c){return new PaperModelClient.Credentials(c,"paper_ai_device","paper_ai_device");}
 static void refresh(){Home h=visible;if(h!=null)h.runOnUiThread(()->{if(visible==h)h.refreshLibraries();});}
 final Map<String,Mcp.Library> active=new HashMap<>();
 synchronized void clear(){for(Mcp.Library l:active.values())l.revoked=true;active.clear();}
 synchronized Mcp.Library library(Context c,String name)throws Exception{
  SharedPreferences p=grants(c);
  int mode=p.getInt("book:"+name,0);
  if(mode<1||mode>3)throw new SecurityException();
  Catalog.available(Catalog.authorized(c),name);
  if(active.containsKey(name))return active.get(name);
  File root=new File(p.getString("root",""));
  if(!root.getCanonicalFile().getParentFile().equals(new File(c.getFilesDir(),"composer").getCanonicalFile()))throw new SecurityException();
  Mcp.Library l=new Mcp.Library(root,mode>=2,c.getSharedPreferences("paper_library",0),name);
  if(mode>=2){
   String epoch=p.getString("upload_epoch",null);
   if(epoch==null){epoch=UUID.randomUUID().toString();p.edit().putString("upload_epoch",epoch).apply();}
   l.textApi.staging=new File(c.getCacheDir(),"paper-parts/"+BookText.digest(epoch+"|"+root.getName()+"|"+name));
  }
  if(mode==2)l.textApi.approval=(title,body)->{
   Home h=visible;return h!=null&&h.confirmBook(l,title,body);
  };
  active.put(name,l);return l;
 }
 JSONObject execute(Context c,JSONObject row)throws Exception{
  String name=row.getString("name");JSONObject args=row.getJSONObject("arguments"),result;
  try{
   if(Spaces.TOOLS.contains(name)){result=Spaces.run(c,name,args);if(!name.equals("list_workspaces"))clear();}
   else if(name.equals("paper_info")){
    SharedPreferences p=grants(c);
    result=obj("app","Paper","version",c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionName,
     "hierarchy","Workspace > Book > Page (document_id, parent_id) > Block","workspace_id",p.contains("root")?Catalog.authorized(c).getName():"",
     "manage_books",p.getBoolean("manage",false),"physical_page_base",1);
   }else if(name.equals("list_books")||name.equals("list_book_trash"))result=TreeTools.list(c,this,name.equals("list_book_trash"));
   else if(TreeTools.BOOK.contains(name)){result=Catalog.manage(c,Catalog.authorized(c),name,args,false);clear();}
   else{
    if((args.has("workspace_id")||grants(c).getBoolean("spaces",false))&&!Catalog.authorized(c).getName().equals(args.optString("workspace_id")))throw new SecurityException();
    String book=args.getString("book");Mcp.Library l=library(c,book);
    result=RecognitionRequest.handles(name)?RecognitionRequest.run(c,l,name,args):MediaStoreApi.names.contains(name)?MediaStoreApi.run(l,name,args):name.equals("manage_pages")?PageBatch.apply(l,args):PageHistory.tools.contains(name)?PageHistory.call(l,name,args):name.equals("upload_status")?l.textApi.progress(args):BookTags.tools.contains(name)?BookTags.run(l,name,args):name.equals("transfer_page")?TreeTools.transfer(l,library(c,args.getString("destination")),args):TreeTools.PAGE.contains(name)?TreeTools.page(l,name,args):l.call(name,args);
    if(l.revoked||grants(c).getInt("book:"+book,0)==0)throw new SecurityException();
    if(name.equals("update_block"))result.remove("text");
   }
   return obj("changed",result.optInt("changed_count")>0,"response",obj("result",result));
  }catch(IllegalArgumentException|JSONException bad){return obj("response",obj("error","Invalid arguments, reserved name or invalid hierarchy","data_changed",false));}
  catch(SecurityException denied){return obj("response",obj("error","Book permission denied or approval unavailable"));}
 }
 static JSONArray tools(File root)throws Exception{
  JSONArray list=new Mcp(new Mcp.Library(root,true,null,"schema")).tools();
  for(int i=0;i<list.length();i++){
   JSONObject tool=list.getJSONObject(i),schema=tool.getJSONObject("inputSchema");
   if(tool.getString("name").equals("list_books")){tool.put("description","List authorized Books and permissions. Call before accessing a Book.");continue;}
   if(!schema.getJSONObject("properties").has("book")){
    schema.getJSONObject("properties").put("book",obj("type","string","description","Exact name from list_books"));
    schema.getJSONArray("required").put("book");
   }
  }
  list.put(new Mcp(new Mcp.Library(root,false)).tool("upload_status","Resume upload from next_index. sha256 is hex of concatenated UTF-8 text. Cache may expire after 24 hours.","book:string","upload_id:string"));
  TreeTools.add(list);
  RecognitionRequest.schema(list,new Mcp(new Mcp.Library(root,false)));
  for(int i=0;i<list.length();i++){
   JSONObject tool=list.getJSONObject(i),props=tool.getJSONObject("inputSchema").getJSONObject("properties");
   if(tool.getString("name").equals("finish_document"))props.put("sha256",obj("type","string","description","Optional SHA-256 hex of complete UTF-8 body. Mismatches prevent publication."));
   if(props.has("book")||TreeTools.PAGE.contains(tool.getString("name")))props.put("workspace_id",obj("type","string","description","Current ID from paper_info. Mandatory when workspace management is enabled."));
  }
  return list;
 }
 static JSONObject post(String base,String path,String device,JSONObject data)throws Exception{
  HttpURLConnection c=(HttpURLConnection)new URL(base+path).openConnection();
  try{
   c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(10000);
   if(device!=null)c.setRequestProperty("Authorization","Bearer "+device);
   c.setRequestProperty("Content-Type","application/json");c.setDoOutput(true);
   try(OutputStream out=c.getOutputStream()){out.write(data.toString().getBytes(UTF_8));}
   if(c.getResponseCode()==401&&device!=null)return new JSONObject();
   if(c.getResponseCode()!=200)throw new IOException();
   try(InputStream in=c.getInputStream()){return new JSONObject(new String(PaperModelClient.readBounded(in,65536),UTF_8));}
  }finally{c.disconnect();}
 }
 static final java.util.concurrent.ExecutorService io=java.util.concurrent.Executors.newSingleThreadExecutor();
 static void connect(Home h,String url,boolean show,boolean unlink){
  File root=h.composerRoot();
  io.execute(()->{
   try{
    PaperModelClient.Credentials key=keys(h);
    if(!key.hasToken()){
     if(url==null||unlink)return;
     String base=new PaperModelClient.Config(url,"paper","").endpoint.replaceAll("/+$","");
     JSONObject pair=post(base,"/pair",null,obj("tools",tools(root)));
     String d=pair.getString("deviceToken"),a=pair.getString("agentToken");
     if(!d.matches("[a-f0-9]{64}")||!a.matches("[a-f0-9]{64}"))throw new IOException();
     key.save(base,"paper",d+":"+a,false);
    }
    PaperModelClient.Config saved=key.load();String[] tokens=saved.token.split(":");
    if(unlink){
     post(saved.endpoint,"/device/close",tokens[0],new JSONObject());key.clear();AiConnectionService.forget();
     h.runOnUiThread(()->h.msg("已解除配对"));return;
    }
    h.runOnUiThread(()->{
     if(h.isDestroyed()||h.isFinishing())return;
     try{h.startForegroundService(new Intent(h,AiConnectionService.class).putExtra("url",saved.endpoint).putExtra("token",tokens[0]).putExtra("owner","paper"));}
     catch(Exception e){h.msg("请在前台重新连接");}
     if(show)h.aiPanel(saved.endpoint+"/mcp/"+tokens[1]);
    });
   }catch(Exception e){h.runOnUiThread(()->h.msg(unlink?"未确认注销，请重试":"无法连接，请检查中继和网络"));}
  });
 }
}
