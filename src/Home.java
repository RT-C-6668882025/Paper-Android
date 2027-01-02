package studio.paper.workspace;
import android.app.*;
import android.os.*;
import android.content.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.database.Cursor;
import android.view.*;
import android.widget.*;
import android.graphics.*;
import android.graphics.pdf.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class Home extends Chrome {
 final ExecutorService work=Executors.newSingleThreadExecutor();
 SharedPreferences prefs;
 ContentResolver cr;
 int version,page,count;
 Uri root,current;
 LinearLayout list,readerRow,tabletReviewPane;
 boolean tabletReviewOpen;String tabletReviewId,tabletPendingText;
 String title;
 File copy; PaperIntake intake; final String session=UUID.randomUUID().toString();

 LinearLayout screen(){return screen(false);}
 LinearLayout screen(boolean sameDocumentNavigation){
  navSerial++;wanted=-1;nearby.evictAll();pageText=null;readerRow=null;tabletReviewPane=null;version++;LinearLayout l=box(1);l.setBackgroundColor(bg());l.setPadding(0,dp(4),0,dp(6));setContentView(l);
  LinearLayout bar=box(0);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setPadding(dp(12),0,dp(16),0);
  aiBadge=label("",13);aiBadge.setPadding(dp(8),0,dp(8),0);aiBadge.setMinHeight(dp(40));aiBadge.setGravity(Gravity.CENTER);
  aiBadge.setOnClickListener(v->libraryGrant(composerRoot()));aiBadge.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
  aiAction=label("",13);aiAction.setOnClickListener(v->libraryGrant(composerRoot()));aiAction.setTextColor(gray());truncate(aiAction);aiAction.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
  bar.addView(aiBadge);cell(bar,aiAction);l.addView(bar,-1,-2);updateAi();return l;
 }
 void msg(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
 public void onCreate(Bundle b){
  super.onCreate(b);if(b!=null){cameraName=b.getString("paper.camera");batchBook=b.getString("batch.book");batchWorkspace=b.getString("batch.ws");batchId=b.getString("batch.id");}requestWindowFeature(Window.FEATURE_NO_TITLE);com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(getApplicationContext());PaperEditor.Renderer.resources=getAssets();PaperRegions.assets=getAssets();prefs=getSharedPreferences("paper",0);cr=getContentResolver();intake=new PaperIntake(this);
  getWindow().setStatusBarColor(bg());getWindow().setNavigationBarColor(bg());getWindow().getDecorView().setSystemUiVisibility(dark()?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);home();offerExcerptCleanup();
 }
 static final String OLD_EXCERPTS="SELECT b.block_id,b.revision FROM blocks b WHERE b.workspace_id=? AND b.status='confirmed' AND EXISTS(SELECT 1 FROM block_anchors a WHERE a.block_id=b.block_id) ORDER BY b.block_id";
 TreeMap<String,Long> excerptIds(android.database.sqlite.SQLiteDatabase db,String ws){
  TreeMap<String,Long> out=new TreeMap<>();
  try(Cursor c=db.rawQuery(OLD_EXCERPTS,new String[]{ws})){while(c.moveToNext())out.put(c.getString(0),c.getLong(1));}return out;
 }
 void offerExcerptCleanup(){
  String ws=intake.workspace(),key="excerpt_cleanup_067_"+ws;if(prefs.getBoolean(key,false))return;
  work.execute(()->{try{
   TreeMap<String,Long> ids=excerptIds(intake.store.getReadableDatabase(),ws);
   if(ids.isEmpty()){prefs.edit().putBoolean(key,true).apply();return;}
   runOnUiThread(()->{if(isFinishing()||isDestroyed()||!ws.equals(intake.workspace())||current!=null)return;
    new PaperSheet().setTitle("删除旧摘录？").setMessage("当前工作区中有 "+ids.size()+" 条带来源的已确认摘录。删除后，摘录、修订历史及关联记录无法恢复。原始文件、PDF、草稿和已导出的备份不受影响。")
     .setNegativeButton("保留",(q,i)->prefs.edit().putBoolean(key,true).apply())
     .setPositiveButton("删除 "+ids.size()+" 条",(q,i)->work.execute(()->{
      try{android.database.sqlite.SQLiteDatabase db=intake.store.getWritableDatabase();db.beginTransaction();
       try{
        if(!ws.equals(intake.workspace())||!ids.equals(excerptIds(db,ws)))throw new IllegalStateException();
        db.execSQL("CREATE TEMP TABLE IF NOT EXISTS old_excerpt_ids(id TEXT PRIMARY KEY)");
        db.execSQL("DELETE FROM old_excerpt_ids");
        for(String id:ids.keySet())db.execSQL("INSERT INTO old_excerpt_ids VALUES (?)",new Object[]{id});
        String match=" IN (SELECT id FROM old_excerpt_ids)";
        db.execSQL("UPDATE blocks SET parent_id=NULL WHERE parent_id"+match);
        db.execSQL("DELETE FROM block_derivations WHERE block_id"+match+" OR input_block_id"+match);
        if(android.database.DatabaseUtils.longForQuery(db,"SELECT count(*) FROM sqlite_master WHERE type='table' AND name='knowledge_derivations'",null)>0)
         db.execSQL("DELETE FROM knowledge_derivations WHERE child_id"+match+" OR parent_id"+match);
        for(String table:new String[]{"operations","revisions","block_anchors","blocks"})db.execSQL("DELETE FROM "+table+" WHERE block_id"+match);
        db.execSQL("DELETE FROM old_excerpt_ids");db.setTransactionSuccessful();
       }finally{db.endTransaction();}
       prefs.edit().putBoolean(key,true).apply();runOnUiThread(()->msg("已删除 "+ids.size()+" 条旧摘录"));
      }catch(Exception error){runOnUiThread(()->msg("清理未完成，请重新打开应用重试"));}
     })).show();
   });
  }catch(Exception ex){android.util.Log.w("Paper","Cannot read excerpts",ex);}});
 }
 String name(Uri u){
  try(Cursor c=cr.query(u,new String[]{"_display_name"},null,null,null)){
   if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)return c.getString(0);
  }catch(Exception ignored){}String last=u.getLastPathSegment();return last==null?"文档":last;
 }
 TextView shelfAdd,buildLabel,aiBadge,aiInfo,aiAction;
 final Handler aiClock=new Handler(Looper.getMainLooper());
 final Runnable aiTick=new Runnable(){public void run(){
  updateAi();if(intake!=null&&current!=null)intake.updateRecognitionStatus();aiClock.postDelayed(this,1000);
 }};
 final AiConnectionService.Observer liveAi=event->updateAi();
 void updateAi(){
  if(aiBadge==null)return;
  long now=SystemClock.elapsedRealtime(),stamp=AiConnectionService.acknowledged,age=stamp==0?-1:now-stamp;
  boolean paired=BookLink.keys(this).hasToken();
  ((View)aiBadge.getParent()).setVisibility(paired&&!hidden?View.VISIBLE:View.GONE);
  String state=LinkState.label(paired,AiConnectionService.phase,age);
  String title="●  "+state;
  if(!title.contentEquals(aiBadge.getText())){
   aiBadge.setText(title);aiBadge.setContentDescription("AI 连接状态："+state);
   aiBadge.setTextColor(state.equals("已就绪")?(dark()?0xff93d5bc:0xff286453):!paired?gray():blue());
  }
  String action=paired&&now-AiConnectionService.actionTime<4500?AiConnectionService.lastAction:"";
  String task=AiAccess.task();
  SharedPreferences access=BookLink.grants(this);
  if(paired&&action.isEmpty())action=task.isEmpty()?AiAccess.summary(access,composerRoot(),current==null?chosenBook:null):task;
  if(AiConnectionService.awaiting)action="等待你确认编辑";
  if(!action.contentEquals(aiAction.getText()))aiAction.setText(action);
  if(aiInfo!=null){
   String info=state+(paired&&age>=0?" · 上次中继响应 "+age/1000+" 秒前":"");
   String scope=AiAccess.summary(access,composerRoot(),null);
   info+="\n"+scope+" · 工作区管理"+(access.getBoolean("spaces",false)?"已开":"已关")+" · 知识库管理"+(access.getBoolean("manage",false)?"已开":"已关");
   info+="\n"+(getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())?"已豁免电池优化":"未豁免电池优化");
   if(!task.isEmpty())info+="\n"+task;
   if(!getSystemService(android.app.NotificationManager.class).areNotificationsEnabled())info+="\n通知已关闭，后台无法提醒确认";
   if(!info.contentEquals(aiInfo.getText()))aiInfo.setText(info);
  }
 }
 PageText pageText;
 String chosenBook;
 void newHandout(){createPage(false);}
 void createPage(boolean attach){
  Shelf snapshot=activeShelf;
  if(snapshot==null||!snapshot.workspace.equals(intake.workspace())){msg("请等待首页加载完成");return;}
  File root=composerRoot();
  java.util.function.Consumer<String> select=book->{
   if(!root.equals(composerRoot())||isDestroyed())return;
   try{
    final String bookId=Catalog.requireActive(root,book);
    input("",attach?"新建页面并添加附件":"新建页面","页面标题",v->{
     if(!root.equals(composerRoot())||isDestroyed())return;
     String title=v.trim().isEmpty()?"未命名页面":v.trim();
     work.execute(()->{try{
      PaperEditor.Document doc;
      synchronized(PaperEditor.class){
       if(!bookId.equals(Catalog.requireActive(root,book)))throw new IOException();
       doc=PaperEditor.Document.newDraft(root,title,"");
       doc.confirmReview(0,book);
      }
      runOnUiThread(()->{
       if(!root.equals(composerRoot())||isDestroyed())return;
       chosenBook=book;refreshLibraries();
       if(attach)MediaPanel.attachTo(this,doc);
       else PaperEditor.openDocument(this,doc,this::refreshLibraries,this::exportComposer,this::showComposerSources);
      });
     }catch(Exception failed){runOnUiThread(()->msg("页面未能创建，请核对知识库后重试"));}});
    });
   }catch(Exception e){msg("知识库已变化，请重新选择");refreshLibraries();}
  };
  if(chosenBook!=null){select.accept(chosenBook);return;}
  if(snapshot.books.isEmpty()){new LibraryMenu(this).create(select);return;}
  ArrayList<String> names=new ArrayList<>(snapshot.books.keySet());names.add("＋ 新建知识库");
  popup("选择页面所属知识库",names.toArray(new String[0]),i->{
   if(!root.equals(composerRoot()))return;
   if(i==names.size()-1)new LibraryMenu(this).create(select);else select.accept(names.get(i));
  });
 }
 Desk desk;
 void searchShelf(){
  if(desk!=null&&desk.shelf==activeShelf&&desk.active()){desk.search();return;}
  LibraryPanel p=new LibraryPanel();p.show();
  if(p.search!=null)p.search.post(()->{
   if(p.search.isAttachedToWindow()){p.search.requestFocus();getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(p.search,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);}
  });
 }
 String cameraName;
 View shelfOrigin;
 final Set<String> foldedPages=new HashSet<>();
 Shelf activeShelf;
 @Override protected void onSaveInstanceState(Bundle state){
  super.onSaveInstanceState(state);state.putString("paper.camera",cameraName);state.putString("batch.book",batchBook);state.putString("batch.ws",batchWorkspace);state.putString("batch.id",batchId);
 }
 File photos(){return new File(getCacheDir(),"paper-camera");}
 Uri photoUri(File file){return androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".capture",file);}
 void takePhoto(){
  File file=null;
  try{
   photos().mkdirs();file=File.createTempFile("Paper-",".jpg",photos());cameraName=file.getName();
   Uri output=photoUri(file);
   Intent intent=new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
   intent.putExtra(android.provider.MediaStore.EXTRA_OUTPUT,output);
   intent.setClipData(ClipData.newRawUri("Photo",output));
   intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_READ_URI_PERMISSION);
   startActivityForResult(intent,731);
  }catch(Exception ex){if(file!=null)file.delete();cameraName=null;msg("无法打开相机，请从相册导入");}
 }
 void addPaper(){
  String[] names={"拍照","导入图片或 PDF","新建页面"};String[] icons={"camera","import","pen"};
  Dialog d=new Dialog(this);d.requestWindowFeature(Window.FEATURE_NO_TITLE);
  LinearLayout stack=box(1);stack.setBackground(round(sheet(),22));stack.setPadding(dp(16),dp(8),dp(16),dp(12));
  TextView title=label("添加资料",22);title.setAccessibilityHeading(true);stack.addView(title);
  for(int i=0;i<names.length;i++){
   int k=i;TextView item=action(names[i],()->{d.dismiss();if(k==0)takePhoto();else if(k==1)pick(2);else newHandout();});
   item.setTextColor(ink());item.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);item.setMinHeight(dp(56));leading(item,icons[i],blue());stack.addView(item,-1,-2);
  }
  TextView attach=action("添加附件到页面",()->{d.dismiss();MediaPanel.choosePage(this);});attach.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);attach.setTextColor(ink());leading(attach,"plus",blue());stack.addView(attach,-1,-2);
  stack.addView(hairline(),-1,1);stack.addView(action("取消",d::dismiss),-1,-2);showSheet(d,stack);
 }
 ListView pageRail;
 TextView saveStatus;
 void home(){
  WindowManager.LayoutParams light=getWindow().getAttributes();light.screenBrightness=-1;getWindow().setAttributes(light);
  pdfDraft=null;pausedDraft=null;draftUnavailable=false;
  tabletReviewOpen=false;tabletReviewId=null;tabletPendingText=null;
  if(intake!=null)intake.clearDocument();current=null;hidden=false;preview=null;board=null;undo.clear();redo.clear();dirty=false;select=false;zoomPage=-1;
  String key=prefs.getString("root","");root=key.isEmpty()?null:Uri.parse(key);
  LinearLayout l=screen();int token=version;
  LinearLayout top=box(0);TextView head=label("Paper",34);head.setTypeface(roman());head.setLetterSpacing(-.035f);head.setAccessibilityHeading(true);truncate(head);cell(top,head);
  try{
   android.content.pm.PackageInfo pkg=getPackageManager().getPackageInfo(getPackageName(),0);
   buildLabel=label("v"+pkg.versionName+" · "+pkg.getLongVersionCode(),13);
   buildLabel.setTextColor(gray());buildLabel.setSingleLine();buildLabel.setPadding(dp(5),0,dp(10),0);
   buildLabel.setVisibility(View.GONE);top.addView(buildLabel);
  }catch(android.content.pm.PackageManager.NameNotFoundException impossible){throw new IllegalStateException(impossible);}
  boolean legacy=!prefs.getStringSet("trees",Collections.emptySet()).isEmpty()||!prefs.getStringSet("restored_workspaces",Collections.emptySet()).isEmpty();
  top.addView(glyph("search","搜索全部文档",false,this::searchShelf));
  top.addView(glyph("more","更多",false,()->popup("纸页 0.6.36",new String[]{"管理文档","外部连接 · MCP","备份 / 恢复","外观","管理知识库","切换工作区","阅读助手 · 模型 API"},i->{if(i==0)knowledge();else if(i==2)backupMenu();else if(i==3)appearance();else if(i==4)new LibraryMenu(this).show();else if(i==5)spaces();else if(i==6)ReaderAI.settings(this,()->msg("阅读助手已配置"));else libraryGrant(composerRoot());})));narrow(l,top,1160,12);
  ScrollView sc=new ScrollView(this);sc.setFillViewport(true);LinearLayout content=box(1);content.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);sc.addView(content);list=box(1);list.setGravity(Gravity.TOP);narrow(content,list,1144,20);
  FrameLayout stage=new FrameLayout(this);stage.addView(sc,-1,-1);fill(l,stage);
  sc.setClipToPadding(false);sc.setPadding(0,0,0,dp(100));
  TextView plus=glyph("plus","添加资料",false,this::addPaper);touch(plus,clay(),30);color(plus,!dark()&&clay()==blue()?Color.WHITE:0xff261914);plus.setElevation(dp(5));
  FrameLayout.LayoutParams fp=new FrameLayout.LayoutParams(dp(60),dp(60),Gravity.END|Gravity.BOTTOM);
  fp.setMargins(0,0,dp(22),dp(24));stage.addView(plus,fp);shelfAdd=plus;
  stage.addOnLayoutChangeListener((v,x,y,r,b,ox,oy,or,ob)->{int inset=Math.max(dp(22),(r-x-dp(1144))/2);if(fp.rightMargin!=inset){fp.rightMargin=inset;plus.post(()->plus.setLayoutParams(fp));}});
  refreshLibraries();
 }
 void refreshLibraries(){
  if(current!=null||list==null)return;
  int token=version;String ws=intake.workspace();File dir=composerRoot(ws);
  work.execute(()->{try{
   final org.json.JSONArray docs;final Set<String> catalogs;synchronized(PaperEditor.class){docs=PaperEditor.Document.scan(dir,false);catalogs=new Catalog(dir).names(false);}
   SharedPreferences meta=getSharedPreferences("paper_library",MODE_PRIVATE);
   runOnUiThread(()->{
    if(token!=version||current!=null||!ws.equals(intake.workspace()))return;
    activeShelf=new Shelf(this,ws,meta,docs);for(String n:catalogs)activeShelf.books.computeIfAbsent(n,k->new ArrayList<>());activeShelf.render();
   });
  }catch(Exception error){runOnUiThread(()->{if(token==version)msg("无法读取知识库");});}});
 }
 TextView zoomKey(String text,String hint,Runnable fn){
  TextView key=action(text,fn);key.setPadding(0,0,0,0);key.setTextSize(text.length()>1?14:24);key.setMinWidth(dp(48));key.setMinHeight(dp(48));key.setContentDescription(hint);return key;
 }
 void boardZoom(float factor){
  if(board==null)return;board.scaleAt(board.getWidth()/2f,board.getHeight()/2f,factor==0?1:board.zoom*factor);
  if(board.zoom<=1){board.offsetX=board.offsetY=0;}board.invalidate();
 }
 void spaces(){
  ArrayList<String> ids=new ArrayList<>(prefs.getStringSet("trees",Collections.emptySet()));
  ArrayList<String> names=new ArrayList<>();
  for(String id:ids)names.add(prefs.getString("name"+id,"文件夹")+" · "+Uri.parse(id).getAuthority());
  ArrayList<String> restored=new ArrayList<>(prefs.getStringSet("restored_workspaces",Collections.emptySet()));Collections.sort(restored);
  names.add("本机默认工作区");for(String ws:restored)names.add(prefs.getString("workspace:"+ws,"恢复工作区 "+ws.substring(0,8)));
  popup("工作区",names.toArray(new String[0]),i->{
   if(i<ids.size()){prefs.edit().putString("root",ids.get(i)).apply();home();}
   else if(i==ids.size()){prefs.edit().remove("root").putString("managed_ws","local").apply();home();}
   else if(i<ids.size()+1+restored.size()){prefs.edit().remove("root").putString("managed_ws",restored.get(i-ids.size()-1)).apply();home();}

  });
 }
 void pick(int code){
  Intent i=new Intent(code==1?Intent.ACTION_OPEN_DOCUMENT_TREE:code==2?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT);
  if(code!=1)i.addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf");
  if(code==2)i.setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/pdf","image/*","text/plain","text/markdown"});
  if(code==3)i.putExtra(Intent.EXTRA_TITLE,"笔记.pdf");
  i.addFlags(67);try{startActivityForResult(i,code);}catch(Exception ex){msg("未找到系统文件选择器");}
 }
 MediaPanel mediaPanel;androidx.media3.exoplayer.ExoPlayer mediaPlayer;
 SourceMerge sourceMerge;
 protected void onActivityResult(int code,int result,Intent data){
  super.onActivityResult(code,result,data);
  if(code==MediaPanel.PICK||code==MediaPanel.SAVE){
   MediaPanel panel=mediaPanel;mediaPanel=null;
   if(panel!=null&&result==RESULT_OK&&data!=null&&data.getData()!=null)panel.result(code,data.getData());
   return;
  }
  if(code==9270){SourceMerge merge=sourceMerge;sourceMerge=null;if(merge!=null&&result==RESULT_OK&&data!=null&&data.getData()!=null)merge.read(data.getData());return;}
  if(code==873){
   if(result==RESULT_OK&&data!=null&&data.getData()!=null){
    Uri uri=data.getData();
    work.execute(()->{
     try(InputStream in=getContentResolver().openInputStream(uri)){
      org.json.JSONObject theme=new org.json.JSONObject(new String(PaperModelClient.readBounded(in,8192),java.nio.charset.StandardCharsets.UTF_8));
      int light=accent(theme.getString("light"),false),night=accent(theme.getString("dark"),true);
      runOnUiThread(()->{if(!isDestroyed())applyColors(light,night);});
     }catch(Exception e){runOnUiThread(()->msg("请选择含 light 和 dark 的 JSON 配色，文字对比度需达到 4.5:1"));} 
    });
   }
   return;
  }
  if(code==731){
   if(cameraName==null)return;
   File photo=new File(photos(),cameraName);cameraName=null;
   if(result!=RESULT_OK||photo.length()==0){photo.delete();if(result==RESULT_OK)msg("相机没有返回照片");return;}
   open(photoUri(photo));work.execute(()->photo.delete());return;
  }
  if(PaperEditor.handleActivityResult(this,code,result,data))return;
  if(code==8&&(result!=RESULT_OK||data==null)){batchBook=batchWorkspace=batchId=null;return;}
  if(code==8){ArrayList<Uri> uris=new ArrayList<>();android.content.ClipData clips=data.getClipData();if(clips!=null)for(int i=0;i<clips.getItemCount();i++)uris.add(clips.getItemAt(i).getUri());else if(data.getData()!=null)uris.add(data.getData());importBatch(uris);return;}
  if(result!=RESULT_OK||data==null||data.getData()==null){if(code==4)exportSource=null;return;}
  Uri u=data.getData();if(code==11){try{cr.takePersistableUriPermission(u,data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION));if(pendingSyncDoc!=null){prefs.edit().putString("paper_sync_tree:"+pendingSyncDoc.id,u.toString()).apply();syncComposer(pendingSyncDoc,pendingSyncKind,u);pendingSyncDoc=null;}}catch(Exception ex){msg("未取得长期文件夹授权，未同步");}return;}if(code==4){File expected=exportSource;exportSource=null;if(expected==null||expected!=copy||current==null){msg("阅读状态已变化，未导出。请重新打开文件后另存");return;}save(u);return;}if(code==5){photo(u);return;}if(code==9){exportBackup(u);return;}if(code==10){restoreBackup(u);return;}if(code==7){PaperEditor.Document doc=editorExport;String kind=editorKind;if(doc!=null)work.execute(()->{try(OutputStream out=cr.openOutputStream(u,"wt")){if("bundle".equals(kind))doc.exportBundle(out);else try(InputStream in=new FileInputStream("md".equals(kind)?doc.currentMd():doc.currentPdf())){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}runOnUiThread(()->msg("页面已导出"));}catch(Exception ex){runOnUiThread(()->msg("导出失败"));}});return;}
  if(code==1){
   try{cr.takePersistableUriPermission(u,data.getFlags()&3);}catch(Exception e){msg("此位置不能长期授权，请单独打开 PDF");return;}
   Set<String> ids=new HashSet<>(prefs.getStringSet("trees",Collections.emptySet()));ids.add(u.toString());
   prefs.edit().putStringSet("trees",ids).putString("root",u.toString()).apply();home();
  }else if(code==2)open(u);else if(code==3)blank(u,null);
 }
 void backupMenu(){
  new PaperSheet().setTitle("工作区备份与恢复").setMessage("保存原件、识别、来源、知识库、页面、附件、收藏、排序、回收状态及笔迹。AI 授权不随备份迁移。恢复创建独立本机工作区，不覆盖现有记录。")
   .setPositiveButton("导出",(d,i)->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE,"Paper-workspace.zip"),9))
   .setNeutralButton("恢复",(d,i)->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip"),10))
   .setNegativeButton("取消",null).show();
 }
 void exportBackup(Uri dest){
  String ws=intake.workspace();work.execute(()->{File archive=new File(getCacheDir(),"paper-backup-"+UUID.randomUUID()+".zip");try{
   intake.store.exportWorkspace(ws,archive);
   try(InputStream in=new FileInputStream(archive);OutputStream out=cr.openOutputStream(dest,"wt")){byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);}
   runOnUiThread(()->msg("工作区备份已导出"));
  }catch(Exception e){runOnUiThread(()->msg("备份失败："+PaperStore.userError(e)));}finally{archive.delete();}});
 }
 void restoreBackup(Uri src){
  new PaperSheet().setTitle("恢复为新的独立工作区").setMessage("验证备份摘要后再恢复，不覆盖已有工作区。请为备份和解压后的内容预留空间。").setNegativeButton("取消",null).setPositiveButton("恢复",(d,i)->{
   String ws=UUID.randomUUID().toString();work.execute(()->{File archive=null;try{
    archive=File.createTempFile("paper-restore-",".zip",getCacheDir());
    try(InputStream in=cr.openInputStream(src);OutputStream out=new FileOutputStream(archive)){
     PaperStoreArchive.copyArchive(in,out,getCacheDir());
    }
    boolean hasState=intake.store.restoreWorkspace(archive,ws).optBoolean("includes_page_state");
    runOnUiThread(()->{Set<String> list=new HashSet<>(prefs.getStringSet("restored_workspaces",Collections.emptySet()));list.add(ws);prefs.edit().putStringSet("restored_workspaces",list).putString("managed_ws",ws).remove("root").apply();home();if(hasState)msg("恢复成功，已切换到新工作区");else popup("已恢复到新工作区。旧备份不含页面回收状态、收藏或自定义排序。请先核对页面，再授权 AI。",new String[]{"知道了"},k->{});});
   }catch(Exception e){runOnUiThread(()->msg("恢复失败："+PaperStore.userError(e)));}finally{if(archive!=null)archive.delete();}});
  }).show();
 }
 String batchBook,batchWorkspace,batchId;
 void pickBatch(String book){
  try{batchId=Catalog.requireActive(composerRoot(),book);}catch(Exception e){msg("知识库已变化，请重新选择");return;}
  batchBook=book;batchWorkspace=intake.workspace();

  Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/pdf","image/*","text/plain","text/markdown"}).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
  i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivityForResult(i,8);
 }
 void importBatch(List<Uri> uris){
  String book=batchBook,target=batchWorkspace,owner=batchId,ws=intake.workspace();
  batchBook=batchWorkspace=batchId=null;
  if(uris.isEmpty())return;
  if(book==null||owner==null||!ws.equals(target)){msg("导入目标已变化，请重新选择知识库");return;}
  msg("开始导入 "+uris.size()+" 份资料");
  work.execute(()->{
   int ok=0;ArrayList<String> errors=new ArrayList<>();
   for(Uri uri:uris){File raw=null;String name=name(uri);try{
    raw=File.createTempFile("batch-import-",".data",getCacheDir());
    try(InputStream input=cr.openInputStream(uri)){MediaStoreApi.store(input,raw);}
    String mime=PaperSourceView.mime(cr.getType(uri),name);
    if("application/pdf".equals(mime))try(PdfRenderer pdf=reader(raw)){if(pdf.getPageCount()==0)throw new IOException();}
    synchronized(PaperEditor.class){
     if(!owner.equals(Catalog.requireActive(composerRoot(ws),book)))throw new IOException("知识库已变化");
     MediaStoreApi.importPage(composerRoot(ws),book,name,raw,mime==null?"":mime);ok++;
    }
   }catch(Exception e){errors.add(name+"："+PaperStore.userError(e));}
   finally{if(raw!=null)raw.delete();}
   }
   final String report=book+" · 已导入 "+ok+"/"+uris.size()+" 页，原件保存在页面附件中"+(errors.isEmpty()?"":"\n"+android.text.TextUtils.join("\n",errors));
   runOnUiThread(()->{if(!isDestroyed()&&ws.equals(intake.workspace())){refreshLibraries();popup(report,new String[]{"完成"},k->{});}});
  });
 }
 final class LibraryPanel {

  String libraryName=null;
  final String workspace=intake.workspace();
  boolean saving;
  final TreeSet<String> bookNames=new TreeSet<>();


  final HashMap<String,String> contents=new HashMap<>();
  final String prefix="organize:"+workspace+":";
  final SharedPreferences meta=getSharedPreferences("paper_library",MODE_PRIVATE);
  final ArrayList<String> ids=new ArrayList<>();
  final HashMap<String,org.json.JSONObject> docs=new HashMap<>();
  final LinkedHashSet<String> checked=new LinkedHashSet<>();
  final String[] filters={"全部","收藏","最近打开","回收站","旧路径"};
  final String[] orders={"页面层级","名称","页数","最近打开","导入顺序"};
  int mode,order;boolean multiple;
  Dialog dialog;LinearLayout rows,bar;EditText search;TextView filter,sort,selectMany;
  String key(String id,String prop){return prefix+id+":"+prop;}
  String nameOf(String id){
   org.json.JSONObject doc=docs.get(id);
   String origin=doc.optString("version_id",id);
   String title=meta.getString(key(origin,"name"),doc.optString("name"));
   return origin.equals(id)?title:meta.getString(key(id,"name"),title);
  }
  String path(String id){return meta.getString(key(id,"path"),"");}
  boolean flag(String id,String prop){return meta.getBoolean(key(id,prop),false);}
  long recent(String id){return meta.getLong(key(id,"recent"),0);}
  final ArrayList<String> missingLinks=new ArrayList<>();
  void viewOptions(){
   ArrayList<String> options=new ArrayList<>(Arrays.asList(filters).subList(0,hasLegacyPaths()?5:4));
   int count=options.size();
   if(libraryName==null&&!missingLinks.isEmpty())options.add("未找到原页面的旧引用（"+missingLinks.size()+"）");
   popup("查看",options.toArray(new String[0]),i->{
    if(!active(generation))return;
    if(i==count){
     popup("旧引用仍保留，原页面可能尚未确认",missingLinks.toArray(new String[0]),k->
      popup(missingLinks.get(k),new String[]{"知道了"},ignored->{}));
     return;
    }
    mode=i;limit=80;checked.clear();order=i==2?3:0;refresh();
   });
  }
  boolean hasLegacyPaths(){
   for(String id:ids)if(!path(id).isEmpty()&&(libraryName==null||libraryName.equals(docs.get(id).optString("library"))))return true;
   return false;
  }
  void show(){
   try{
    {
     org.json.JSONArray files;
     synchronized(PaperEditor.class){files=PaperEditor.Document.scan(composerRoot(),false);bookNames.addAll(new Catalog(composerRoot()).names(false));}
     for(int i=0;i<files.length();i++){
      org.json.JSONObject item=files.getJSONObject(i);if(item.optBoolean("pending_review"))continue;
      String docId=item.getString("document_id"),id="pdf-"+docId;
      org.json.JSONArray layout=item.optJSONArray("layout");int pages=1;
      if(layout!=null)for(int j=0;j<layout.length();j++)pages=Math.max(pages,1+layout.getJSONObject(j).optInt("page"));
      bookNames.add(PaperEditor.Document.libraryName(item));contents.put(id,PaperEditor.Document.toMarkdown(item.getJSONArray("blocks")).toLowerCase(Locale.ROOT));
      ids.add(id);docs.put(id,new org.json.JSONObject().put("version_id",id).put("doc",docId).put("order",item.optInt("sort_order")).put("parent",item.optString("parent_id")).put("library",PaperEditor.Document.libraryName(item)).put("name",item.optString("title","未命名")).put("page_count",pages).put("rev",item.optLong("revision")));
     }
    }
    for(String alias:meta.getStringSet(prefix+"copies",Collections.emptySet())){
     if(!alias.matches("link-[A-Za-z0-9_-]{1,128}"))continue;
     String origin=meta.getString(key(alias,"origin"),"");
     if(!origin.startsWith("pdf-")||!docs.containsKey(origin)){
      missingLinks.add(meta.getString(key(alias,"name"),alias)+" · "+alias+" → "+(origin.isEmpty()?"原页面未知":origin));
      continue;
     }
     if(!flag(origin,"trash")){ids.add(alias);docs.put(alias,docs.get(origin));}
    }
   }catch(Exception e){msg("读取页面失败");return;}
   indexPages();
   dialog=new Dialog(Home.this);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
   LinearLayout layout=box(1);layout.setBackgroundColor(bg());layout.setPadding(dp(10),dp(6),dp(10),dp(6));
   LinearLayout top=box(0);top.addView(glyph("back","返回",false,dialog::dismiss));TextView heading=label(libraryName==null?"全部文档":"知识库 · "+libraryName,21);heading.setAccessibilityHeading(true);truncate(heading);cell(top,heading);
   selectMany=action("多选",()->{multiple=!multiple;checked.clear();refresh();});top.addView(selectMany);
   top.addView(glyph("more","管理选项",false,()->popup("管理选项",new String[]{"整理顶层页面","批量导入","知识库权限","备份 / 恢复"},i->{
    if(i==3){dialog.dismiss();backupMenu();return;}
    chooseBook(book->{
     if(i==0&&activeShelf!=null&&activeShelf.workspace.equals(workspace)){dialog.setOnDismissListener(null);dialog.dismiss();new PageOrganizer(new PageActions(activeShelf,book),"").open();}
     else if(i==1)popup("导入到「"+book+"」？每个文件新建一页，原件作为附件，沿用本库 AI 权限。",new String[]{"选择文件"},k->{dialog.dismiss();pickBatch(book);});
     else libraryGrant(composerRoot(),book);
    });
   })));layout.addView(top);
   search=new EditText(Home.this);search.setHint("搜索标题、正文或知识库");search.setSingleLine();search.setTextSize(16);search.setBackground(round(surface(),14));search.setPadding(dp(14),0,dp(10),0);search.setMinimumHeight(dp(48));search.setTextColor(ink());search.setHintTextColor(gray());search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);layout.addView(search,-1,-2);
   LinearLayout options=box(0);filter=action("全部",this::viewOptions);
   truncate(filter);cell(options,filter);sort=action("排序",()->popup("排序",orders,i->{order=i;refresh();}));options.addView(sort);layout.addView(options);
   ScrollView sc=new ScrollView(Home.this);rows=box(1);rows.setGravity(Gravity.TOP);sc.addView(rows);fill(layout,sc);
   bar=box(0);layout.addView(bar);for(int child=0;child<layout.getChildCount();child++)limitWidth(layout.getChildAt(child),720);
   search.addTextChangedListener(new android.text.TextWatcher(){
    public void beforeTextChanged(CharSequence s,int a,int b,int c){}
    public void onTextChanged(CharSequence s,int a,int b,int c){}
    public void afterTextChanged(android.text.Editable s){
     generation++;checked.clear();limit=80;bar.removeAllViews();rows.removeAllViews();
     search.removeCallbacks(delayedSearch);search.postDelayed(delayedSearch,120);
    }
   });
   dialog.setOnDismissListener(q->{generation++;search.removeCallbacks(delayedSearch);if(current==null)refreshLibraries();});dialog.setContentView(layout);dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
   dialog.show();dialog.getWindow().setLayout(-1,-1);refresh();appear(layout,false);
  }
  void chooseBook(java.util.function.Consumer<String> fn){
   if(libraryName!=null){fn.accept(libraryName);return;}
   if(bookNames.isEmpty()){msg("请先新建知识库");return;}
   String[] names=bookNames.toArray(new String[0]);popup("选择知识库",names,i->fn.accept(names[i]));
  }
  final Map<String,Integer> depths=new HashMap<>();
  final ArrayList<String> hierarchy=new ArrayList<>();
  final Map<String,String> keywords=new HashMap<>();
  volatile int generation;
  String lastQuery;
  Set<String> lastHits;
  int limit=80;
  final Runnable delayedSearch=()->refresh();
  void indexPages(){
    ArrayList<Shelf.Entry> entries=new ArrayList<>();
    for(String id:ids){
     org.json.JSONObject v=docs.get(id);
     if(!id.equals(v.optString("version_id")))continue;
     Shelf.Entry row=new Shelf.Entry();row.id=id;
     String parent="pdf-"+v.optString("parent");
     row.parent=docs.containsKey(parent)&&docs.get(parent).optString("library").equals(v.optString("library"))?parent:"";
     row.order=meta.getInt(key(id,"order"),v.optInt("order"));entries.add(row);
    }
    entries.sort(Comparator.comparingInt(row->row.order));
    LinkedHashSet<String> rest=new LinkedHashSet<>(ids);
    for(Shelf.Entry row:Shelf.ordered(entries))if(rest.remove(row.id)){
     depths.put(row.id,row.depth);hierarchy.add(row.id);
    }
    hierarchy.addAll(rest);
    for(String id:ids){
     org.json.JSONObject v=docs.get(id);
     keywords.put(id,(nameOf(id)+" "+v.optString("name")+" "+v.optString("library")+" "+path(id)).toLowerCase(Locale.ROOT));
    }
  }
  boolean active(int token){
   return generation==token&&dialog.isShowing()&&!isFinishing()&&!isDestroyed()&&workspace.equals(intake.workspace());
  }
  void refresh(){
   search.removeCallbacks(delayedSearch);
   int token=++generation;
   if(!active(token))return;
   bar.removeAllViews();selectMany.setText(multiple?"完成":"多选");
   filter.setText(filters[mode]+" ▾");sort.setText(orders[order]+" ▾");
   String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);
   if(q.isEmpty()){render(null);return;}
   if(q.equals(lastQuery)){render(lastHits);return;}
   rows.removeAllViews();
   ForkJoinPool.commonPool().execute(()->{
    HashSet<String> hits=new HashSet<>();
    for(String id:ids){
     if(token!=generation)return;
     if(keywords.get(id).contains(q)||contents.getOrDefault(docs.get(id).optString("version_id"),"").contains(q))hits.add(id);
    }
    runOnUiThread(()->{if(active(token)){lastQuery=q;lastHits=hits;render(hits);}});
   });
  }
  void render(Set<String> hits){
   rows.removeAllViews();
   ArrayList<String> shown=new ArrayList<>();
   for(String id:(order==0?hierarchy:ids)){
    if(hits!=null&&!hits.contains(id))continue;
    org.json.JSONObject v=docs.get(id);
    if(libraryName!=null&&!libraryName.equals(v.optString("library")))continue;
    if(!id.equals(v.optString("version_id"))&&flag(v.optString("version_id"),"trash"))continue;
    if(flag(id,"trash")!=(mode==3)||mode==1&&!flag(id,"star")||mode==2&&recent(id)==0||mode==4&&path(id).isEmpty())continue;
    shown.add(id);
   }
   if(order==1)shown.sort((a,b)->nameOf(a).compareToIgnoreCase(nameOf(b)));
   if(order==2)shown.sort((a,b)->Integer.compare(docs.get(b).optInt("page_count"),docs.get(a).optInt("page_count")));
   if(order==3)shown.sort((a,b)->Long.compare(recent(b),recent(a)));
   if(shown.isEmpty())rows.addView(label(ids.isEmpty()?"确认 PDF 并命名后，知识库会显示在这里。":"没有符合条件的内容",15));
   for(String id:shown.subList(0,Math.min(limit,shown.size()))){
    LinearLayout line=box(0);touch(line,checked.contains(id)?tint():sheet(),14);
    int depth=order==0?depths.getOrDefault(id,0):0;
    LinearLayout info=box(1);
    if(depth>0)info.setPaddingRelative(dp(Math.min(depth,3)*12),0,0,0);
    TextView n=label((depth>3?"第 "+(depth+1)+" 层 · ":depth>0?"↳ ":"")+(multiple?(checked.contains(id)?"☑  ":"☐  "):"")+(flag(id,"star")?"★  ":"")+nameOf(id),16);truncate(n);info.addView(n);
    org.json.JSONObject v=docs.get(id);String parent=v.optString("parent");
    TextView details=label(v.optInt("page_count")+" 页 · "+v.optString("library")+(!parent.isEmpty()&&docs.containsKey("pdf-"+parent)?" › "+nameOf("pdf-"+parent):"")+(id.startsWith("link-")?" · 旧引用":"")+(path(id).isEmpty()?"":" · "+path(id)),12);
    details.setTextColor(gray());details.setPadding(dp(12),0,dp(10),dp(8));truncate(details);info.addView(details);cell(line,info);
    line.setOnClickListener(vw->{if(multiple){if(!checked.add(id))checked.remove(id);refresh();}else if(mode==3)manage(Collections.singletonList(id));else openItem(id);});
    line.setOnLongClickListener(vw->{multiple=true;checked.add(id);refresh();return true;});
    if(!multiple)line.addView(glyph("more","管理 "+nameOf(id),false,()->manage(Collections.singletonList(id))));
    if(mode!=3&&id.startsWith("pdf-")&&activeShelf!=null){
     Shelf.Entry entry=activeShelf.byId.get(v.optString("doc"));
     if(entry!=null){
      TextView grip=action("⠿",()->{dialog.setOnDismissListener(null);dialog.dismiss();new PageActions(activeShelf,entry.book).move(entry);});
      grip.setContentDescription("长按拖动到父页面，点按快捷移动");grip.setPadding(0,0,0,0);
      grip.setOnLongClickListener(a->a.startDragAndDrop(ClipData.newPlainText("Paper",""),new View.DragShadowBuilder(line),entry,0));
      line.addView(grip,dp(44),dp(48));
      line.setOnDragListener((target,event)->{
       if(!(event.getLocalState() instanceof Shelf.Entry))return false;
       Shelf.Entry from=(Shelf.Entry)event.getLocalState();
       if(from==entry||!from.book.equals(entry.book))return false;
       switch(event.getAction()){
        case DragEvent.ACTION_DRAG_ENTERED:target.setAlpha(.45f);break;
        case DragEvent.ACTION_DRAG_EXITED:case DragEvent.ACTION_DRAG_ENDED:target.setAlpha(1);break;
        case DragEvent.ACTION_DROP:
         target.setAlpha(1);
         if(activeShelf.byId.get(from.id)!=from||activeShelf.byId.get(entry.id)!=entry)return false;
         Set<String> seen=new HashSet<>();for(Shelf.Entry ancestor=entry;ancestor!=null&&seen.add(ancestor.id);ancestor=activeShelf.byId.get(ancestor.parent)){
          if(ancestor==from){msg("不能移入自己的子页面");return false;}
         }
         popup("将「"+from.name+"」移入「"+entry.name+"」？",new String[]{"确认移动"},k->{
          if(!dialog.isShowing()||!workspace.equals(intake.workspace())||activeShelf.byId.get(from.id)!=from)return;
          dialog.setOnDismissListener(null);dialog.dismiss();new PageActions(activeShelf,from.book).submit("edit_page",from,null,entry.id);
         });break;
       }
       return true;
      });
     }
    }
    rows.addView(line,-1,-2);gap(rows,4);
   }
   if(shown.size()>limit)rows.addView(action("加载更多（剩余 "+(shown.size()-limit)+"）",()->{limit+=80;refresh();}));
   if(multiple){
    cell(bar,action("全选",()->{checked.addAll(shown);refresh();}));
    cell(bar,action("管理 ("+checked.size()+")",()->{if(!checked.isEmpty())manage(new ArrayList<>(checked));}));
   }
  }
  void openItem(String id){
   try{org.json.JSONObject v=docs.get(id);
    {
     if(!workspace.equals(intake.workspace())||flag(id,"trash")||flag(v.getString("version_id"),"trash")){msg("页面状态已变化，请刷新");return;}
     PaperEditor.Document doc=PaperEditor.Document.existing(composerRoot(workspace),v.getString("doc"));
     PaperEditor.previewLinked(Home.this,doc,search.getText().length()==0?prefs.getInt("position:"+doc.directory.getAbsolutePath(),0):Math.max(0,Desk.matchPage(doc.get(),search.getText().toString().trim().toLowerCase(Locale.ROOT))),null);meta.edit().putLong(key(id,"recent"),System.currentTimeMillis()).apply();dialog.dismiss();return;
    }
   }catch(Exception e){msg("资料打不开");}
  }
  void manage(java.util.List<String> targets){
   if(saving||targets.isEmpty()||!workspace.equals(intake.workspace()))return;
   String first=targets.get(0);boolean single=targets.size()==1;
   boolean starred=true,alias=false,real=false;
   for(String id:targets){if(!flag(id,"star"))starred=false;if(id.startsWith("link-"))alias=true;else real=true;}
   final boolean addStar=!starred,links=alias;
   if(alias&&real){msg("旧引用与页面请分开操作");return;}
   ArrayList<String> menu=new ArrayList<>();
   if(mode==3)menu.add(links?"恢复引用":"恢复");
   else{
    if(single&&!links){menu.add("快捷移动");menu.add("重命名");menu.add("页面操作");}
    menu.add(addStar?"收藏":"取消收藏");menu.add(links?"移除引用":"移入回收站");
   }
   popup(single?nameOf(first):"已选 "+targets.size()+" 项",menu.toArray(new String[0]),i->{
    String op=menu.get(i);
    if(op.endsWith("收藏")){
     SharedPreferences.Editor edit=meta.edit();
     for(String id:targets)edit.putBoolean(key(id,"star"),addStar);
     edit.apply();checked.clear();refresh();return;
    }
    if(links){
     boolean remove=mode!=3;
     popup(op+" · "+targets.size()+" 项，仅影响旧引用，原页面不变",new String[]{"确认"+op},k->{
      if(!workspace.equals(intake.workspace())||!dialog.isShowing())return;
      SharedPreferences.Editor edit=meta.edit();
      for(String id:targets)edit.putBoolean(key(id,"trash"),remove);
      edit.apply();checked.clear();refresh();
     });return;
    }
    if(op.equals("重命名")){
     input(nameOf(first),"重命名页面","输入页面名称",value->{if(value.trim().isEmpty())msg("请输入页面名称");else applyPages(targets,"rename",value.trim());});return;
    }
    if(op.equals("页面操作")||op.equals("快捷移动")){
     Shelf shelf=activeShelf;Shelf.Entry e=shelf==null?null:shelf.byId.get(docs.get(first).optString("doc"));
     if(e==null||!workspace.equals(shelf.workspace)||e.revision!=docs.get(first).optLong("rev")){msg("列表已变化，请刷新");return;}
     PageActions a=new PageActions(shelf,e.book);
     dialog.setOnDismissListener(null);dialog.dismiss();if(op.equals("快捷移动"))a.move(e);else a.page(e);return;
    }
    String book=docs.get(first).optString("library");
    for(String id:targets)if(!book.equals(docs.get(id).optString("library"))){msg("请按知识库分别操作");return;}
    boolean restore=op.equals("恢复");
    LinkedHashSet<String> group=new LinkedHashSet<>(targets);
    boolean more;
    do{
     more=false;
     for(String id:ids){
      if(id.startsWith("link-")||!book.equals(docs.get(id).optString("library")))continue;
      String parent="pdf-"+docs.get(id).optString("parent");
      if(restore&&group.contains(id)&&docs.containsKey(parent)&&flag(parent,"trash"))more|=group.add(parent);
      if(!restore&&group.contains(parent)&&!flag(id,"trash"))more|=group.add(id);
     }
    }while(more);
    if(group.size()>500){msg("每批最多 500 页，请先处理子页面");return;}
    String note=group.size()==targets.size()?"":restore?"（含已回收的父页面）":"（含所有子页面）";
    popup(book+" · "+op+" "+group.size()+" 页"+note,new String[]{"确认"+op},k->applyPages(new ArrayList<>(group),restore?"restore":"trash",""));
   });
  }
  void applyPages(java.util.List<String> targets,String action,String value){
   if(saving||!workspace.equals(intake.workspace()))return;
   saving=true;
   work.execute(()->{
    boolean changed=false;
    try{
     String book=docs.get(targets.get(0)).getString("library");
     Mcp.Library lib=new Mcp.Library(composerRoot(workspace),true,meta,book);
     org.json.JSONArray items=new org.json.JSONArray();
     for(String id:targets){
      org.json.JSONObject v=docs.get(id);
      items.put(Mcp.obj("document_id",v.getString("doc"),"expected_revision",v.getLong("rev")));
     }
     String op=UUID.randomUUID().toString();
     org.json.JSONObject result=action.equals("rename")?TreeTools.page(lib,"edit_page",items.getJSONObject(0).put("action",action).put("value",value).put("operation_id",op)):
       PageBatch.apply(lib,Mcp.obj("items",items,"action",action,"operation_id",op));
     changed=result.optInt("changed_count")==targets.size();
    }catch(Exception ignored){}
    final boolean applied=changed;
    runOnUiThread(()->{
     saving=false;if(isDestroyed()||!workspace.equals(intake.workspace()))return;
     if(!applied)msg("未更改，请检查名称、草稿和页面层级后刷新");
     if(dialog.isShowing())dialog.dismiss();else refreshLibraries();
    });
   });
  }
 }
 void create(){
  if(root==null){pick(3);return;}
  EditText field=new EditText(this);field.setHint("文件名");field.setSingleLine();
  new PaperSheet().setTitle("新建空白 PDF").setView(field).setNegativeButton("取消",null)
   .setPositiveButton("创建",(d,i)->{
    String n=field.getText().toString().trim();if(n.isEmpty())n="笔记";
    blank(root,n.toLowerCase(Locale.ROOT).endsWith(".pdf")?n:n+".pdf");
   }).show();
 }
 void blank(Uri dest,String file){
  int token=version;
  work.execute(()->{
   PdfDocument doc=new PdfDocument();try{
    Uri u=file==null?dest:DocumentsContract.createDocument(cr,DocumentsContract.buildDocumentUriUsingTree(dest,DocumentsContract.getTreeDocumentId(dest)),"application/pdf",file);
    if(u==null)throw new IOException();
    PdfDocument.Page p=doc.startPage(new PdfDocument.PageInfo.Builder(595,842,1).create());p.getCanvas().drawColor(Color.WHITE);doc.finishPage(p);
    try(OutputStream out=cr.openOutputStream(u,"w")){doc.writeTo(out);}
    runOnUiThread(()->{if(token==version)open(u);});
   }catch(Exception e){runOnUiThread(()->msg("创建失败，请检查文件夹写入权限")); }finally{doc.close();}
  });
 }
 void open(Uri u){
  closeTabletReview();
  intake.clearDocument();current=u;LinearLayout l=screen();int token=version;l.addView(action("‹ 首页",this::home));l.addView(label("正在打开资料…",18));l.addView(label("导入会保留受管原件副本，占用本机空间。",14));
  final String sourceWorkspace=intake.workspace();
  work.execute(()->{
   File f=null,view=null;
   try{
    f=File.createTempFile("import",".pdf",getCacheDir());
    try(InputStream in=cr.openInputStream(u);OutputStream out=new FileOutputStream(f)){
     byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
    }
    String n=name(u);String mime=PaperSourceView.mime(cr.getType(u),n);
    view=PaperSourceView.pdf(this,f,mime);
    try(PdfRenderer pdf=reader(view)){
     int pages=pdf.getPageCount();if(pages<1)throw new IOException();
     org.json.JSONObject v=intake.store.importSource(sourceWorkspace,u.toString(),n,mime,pages,f);File rendered=intake.displayFile(v,view);final int stablePages=v.getInt("page_count");
     PdfDraft draft=new PdfDraft(this,sourceWorkspace,u.toString(),v.getString("version_id"));
     File recovered=null;boolean failed=false;
     try{recovered=loadDraft(draft,stablePages);}catch(Exception bad){failed=true;}
     final File saved=recovered;final boolean unavailable=failed;
     runOnUiThread(()->{
      if(version!=token||!sourceWorkspace.equals(intake.workspace()))return;
      try{intake.bind(v);getSharedPreferences("paper_library",MODE_PRIVATE).edit().putLong("organize:"+intake.workspace()+":"+intake.versionId+":recent",System.currentTimeMillis()).apply();intake.original=rendered;pdfDraft=draft;pausedDraft=null;draftUnavailable=unavailable;
       undo.clear();redo.clear();dirty=saved!=null;copy=dirty?saved:rendered;title=n;count=stablePages;
       page=Math.max(0,Math.min(count-1,prefs.getInt(draft.position,0)));render();
       if(unavailable)msg("本机编辑稿暂时无法读取，已保留并打开原件");else if(dirty)msg("已恢复本机编辑稿");}catch(Exception e){home();msg(PaperStore.userError(e));}
     });
    }
    }catch(Exception e){runOnUiThread(()->{if(token==version){home();msg(PaperStore.userError(e));}});}
   catch(OutOfMemoryError e){runOnUiThread(()->{if(token==version){home();msg("内存不足，无法打开这份资料");}});}
   finally{
    // displayFile resolves to the vault original or its durable rendition.
    if(view!=null&&!view.equals(f))view.delete();
    if(f!=null)f.delete();
   }
  });
 }
 PdfRenderer reader(File f)throws IOException{return new PdfRenderer(ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY));}
 Board board;
 TextView backStep,nextStep;
 File background;
 boolean select,busy,hidden;
 final ArrayDeque<File> redo=new ArrayDeque<>();
 LinearLayout header,footer;
 View pageBar,recognitionRow;
 boolean tabletReviewAvailable(){android.content.res.Configuration c=getResources().getConfiguration();return tabletReviewPane!=null&&c.smallestScreenWidthDp>=600&&c.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE&&c.screenWidthDp>=720;}
 void setTabletReviewVisible(){if(pageText!=null)pageText.sync();if(tabletReviewPane!=null){boolean show=tabletReviewOpen&&!hidden&&tabletReviewAvailable();boolean enter=show&&tabletReviewPane.getVisibility()!=View.VISIBLE;tabletReviewPane.setVisibility(show?View.VISIBLE:View.GONE);if(enter)appear(tabletReviewPane,false);}}
 @Override public void onConfigurationChanged(android.content.res.Configuration cfg){super.onConfigurationChanged(cfg);if(pageRail!=null)pageRail.setVisibility(!hidden&&wide()?View.VISIBLE:View.GONE);if(current==null&&list!=null)refreshLibraries();if(pageText!=null)pageText.resize();setTabletReviewVisible();if(intake!=null&&(tabletReviewOpen&&!tabletReviewAvailable()||intake.reviewSheet!=null&&tabletReviewAvailable()))intake.showReview(tabletReviewId);else if(tabletReviewOpen&&tabletReviewAvailable()&&tabletReviewPane.getChildCount()==0)intake.populateTabletReview();}
 void closeTabletReview(){tabletReviewOpen=false;tabletReviewId=null;tabletPendingText=null;setTabletReviewVisible();}

 int zoomPage=-1;
 void toggleBars(){
  if(motion()&&header.getParent() instanceof ViewGroup){
   android.transition.Fade fade=new android.transition.Fade();fade.setDuration(hidden?185:125);
   fade.addTarget(header);fade.addTarget(pageBar);fade.addTarget(footer);if(recognitionRow!=null)fade.addTarget(recognitionRow);
   android.transition.TransitionManager.beginDelayedTransition((ViewGroup)header.getParent(),fade);
  }
  hidden=!hidden;if(pageRail!=null)pageRail.setVisibility(!hidden&&wide()?View.VISIBLE:View.GONE);int v=hidden?View.GONE:View.VISIBLE;
  ((View)aiBadge.getParent()).setVisibility(BookLink.keys(this).hasToken()?v:View.GONE);header.setVisibility(v);footer.setVisibility(expandedTools&&!intake.enabled?v:View.GONE);pageBar.setVisibility(v);if(recognitionRow!=null)recognitionRow.setVisibility(v);setTabletReviewVisible();
 }
 final ExecutorService pagesWorker=Executors.newSingleThreadExecutor();
 volatile int navSerial;
 int wanted=-1;
 TextView previousPage,nextPage,pageCount;
 volatile boolean cachePaused;
 volatile int cacheEpoch;
 void dropPages(){
  cachePaused=true;cacheEpoch++;nearby.evictAll();
 }
 @Override public void onTrimMemory(int level){
  super.onTrimMemory(level);
  if(level>=TRIM_MEMORY_RUNNING_LOW)dropPages();
 }
 @Override public void onLowMemory(){super.onLowMemory();dropPages();}
 @Override protected void onStop(){dropPages();super.onStop();}
 final android.util.LruCache<Integer,Bitmap> nearby=new android.util.LruCache<Integer,Bitmap>((int)Math.min(16L<<20,Runtime.getRuntime().maxMemory()/12)){
  protected int sizeOf(Integer key,Bitmap b){return b.getAllocationByteCount();}
 };
 Bitmap drawPage(File f,int index)throws IOException{
  try(PdfRenderer pdf=reader(f);PdfRenderer.Page p=pdf.openPage(index)){
   float s=2400f/Math.max(p.getWidth(),p.getHeight());
   Bitmap b=Bitmap.createBitmap(Math.max(1,Math.round(p.getWidth()*s)),Math.max(1,Math.round(p.getHeight()*s)),Bitmap.Config.ARGB_8888);
   b.eraseColor(Color.WHITE);p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);return b;
  }
 }
 void warm(File f,int index,int serial,int direction){
  int i=index+direction,epoch=cacheEpoch;
  if(cachePaused||intake.enabled||preview==null||preview.getAllocationByteCount()>nearby.maxSize()||pagesWorker.isShutdown()||i<0||i>=count||nearby.get(i)!=null)return;
  pagesWorker.execute(()->{
   if(serial!=navSerial||cachePaused||epoch!=cacheEpoch)return;
   try{
    Bitmap b=drawPage(f,i);
    runOnUiThread(()->{
     if(serial==navSerial&&copy==f&&!intake.enabled&&!cachePaused&&epoch==cacheEpoch)nearby.put(i,b);
     else b.recycle();
    });
   }catch(OutOfMemoryError oom){runOnUiThread(this::dropPages);}
   catch(Exception ignored){}
  });
 }
 void turn(int delta){navigate((wanted<0?page:wanted)+delta);}
 void navigate(int index){
  if(preview==null||busy||editing||index<0||index>=count||board==null)return;
  final int serial=++navSerial,token=version;File f=copy;int direction=index>=page?1:-1;
  wanted=index;
  previousPage.setEnabled(index>0);nextPage.setEnabled(index+1<count);
  previousPage.setAlpha(index>0?1:.23f);nextPage.setAlpha(index+1<count?1:.23f);
  pagesWorker.execute(()->{
   if(serial!=navSerial)return;
   try{
    Bitmap cached=nearby.get(index);
    Bitmap image=cached==null?drawPage(f,index):cached;
    runOnUiThread(()->{
     if(serial!=navSerial||version!=token||copy!=f||busy||editing){
      if(cached==null)image.recycle();
      return;
     }
     wanted=-1;
     nearby.remove(index);
     if(!cachePaused&&!intake.enabled&&preview!=null)nearby.put(page,preview);
     page=index;Reading.locate(pageRail,page);zoomPage=index;int stamp=++version;
     intake.pageChanged();board.hits=Collections.emptyList();preview=image;board.setPage(image);
     pageCount.setText((page+1)+" / "+count);pageCount.setContentDescription("第 "+(page+1)+" 页，共 "+count+" 页，跳转页码");
     if(pdfDraft!=null&&pausedDraft==null)prefs.edit().putInt(pdfDraft.position,page).apply();
     if(motion()){board.animate().cancel();board.setTranslationX(direction*dp(18));board.animate().translationX(0).setDuration(145).start();}
     intake.loadInk();if(!hidden)intake.bar();if(intake.enabled)intake.load();
     int width=image.getWidth(),height=image.getHeight();
     work.execute(()->{
      if(serial!=navSerial)return;
      try{List<Board.Hit> hits=Board.index(f,index,width,height);
       runOnUiThread(()->{if(stamp==version)board.hits=hits;});
      }catch(Exception|OutOfMemoryError ignored){}
     });
     warm(f,index,serial,direction);
    });
   }catch(Exception|OutOfMemoryError failure){
    if(failure instanceof OutOfMemoryError)runOnUiThread(this::dropPages);
    runOnUiThread(()->{if(serial==navSerial&&version==token){
     wanted=-1;previousPage.setEnabled(page>0);nextPage.setEnabled(page+1<count);
     previousPage.setAlpha(page>0?1:.23f);nextPage.setAlpha(page+1<count?1:.23f);
     new PaperSheet().setTitle("第 "+(index+1)+" 页加载失败").setPositiveButton("重试",(d,i)->navigate(index)).setNegativeButton("取消",null).show();
    }});
   }
  });
 }

 void historyStyle(){
  if(backStep==null||board==null)return;
  boolean a=editing?!board.strokes.isEmpty():!undo.isEmpty(),b=editing?!board.undone.isEmpty():!redo.isEmpty();
  backStep.setEnabled(a);nextStep.setEnabled(b);backStep.setAlpha(a?1:.26f);nextStep.setAlpha(b?1:.26f);
 }
 PdfDraft pdfDraft;
 File pausedDraft;
 boolean draftUnavailable;
 File loadDraft(PdfDraft draft,int pages)throws Exception{
  File recovered=draft.restore(this,pages);
  if(recovered!=null)temps.add(recovered);
  return recovered;
 }
 void switchPdfView(){
  if(busy)return;
  if(pausedDraft!=null){copy=pausedDraft;pausedDraft=null;dirty=true;}
  else if(dirty){pausedDraft=copy;copy=intake.original;dirty=false;}
  else return;
  select=false;intake.enabled=false;intake.inkActive=false;intake.ink=null;render();
 }
 void discardPdfDraft(){
  if(busy||!dirty)return;
  new PaperSheet().setTitle("放弃本机修改？").setMessage("将删除这个版本的本机编辑稿。原件和已导出的文件不受影响。")
    .setNegativeButton("取消",null).setPositiveButton("放弃修改",(d,i)->publishPdf(intake.original,()->{
     undo.clear();redo.clear();copy=intake.original;dirty=false;render();
    })).show();
 }
 boolean canEditPdf(){
  if(busy)return false;
  if(pdfDraft==null||draftUnavailable){msg("本机编辑稿无法读取，已保留，请检查存储空间后重新打开");return false;}
  if(pausedDraft!=null){msg("正在查看原件，请先返回编辑稿");return false;}
  return true;
 }
 void publishPdf(File next,Runnable apply){
  if(!canEditPdf())return;
  final int token=version;final PdfDraft draft=pdfDraft;
  final boolean original=next.equals(intake.original);
  busy=true;
  work.execute(()->{
   try{
    draft.save(original?null:next);
    runOnUiThread(()->{if(token==version){busy=false;apply.run();}});
   }catch(Exception|OutOfMemoryError e){runOnUiThread(()->{if(token==version){
    busy=false;msg("本次修改未保存，上一版已保留。请检查可用空间或重新打开文件");
   }});}
  });
 }
 void history(boolean forward){
  if(busy)return;
  if(pausedDraft!=null)return;
  if(editing){board.strokeHistory(forward);historyStyle();return;}
  ArrayDeque<File> from=forward?redo:undo;
  if(from.isEmpty())return;
  File target=from.peek();
  publishPdf(target,()->{(forward?undo:redo).push(copy);copy=from.pop();dirty=!copy.equals(intake.original);render();});
 }
 void historyButtons(LinearLayout t){
  backStep=glyph("undo","撤销",false,()->history(false));nextStep=glyph("redo","重做",false,()->history(true));
  t.addView(backStep);t.addView(nextStep);historyStyle();
 }
 void initBoard(LinearLayout l){
  Board old=board;board=new Board(this);
  if(old!=null&&zoomPage==page){board.zoom=old.zoom;board.offsetX=old.offsetX;board.offsetY=old.offsetY;}
  zoomPage=page;fill(l,board);
 }
 boolean expandedTools;
 void tools(LinearLayout l){
  expandedTools=select;
  footer=dock(l);
  String[] labels={"选择","文字","图片","画笔","图层"};
  String[] ids={"select","text","image","pen","layers"};
  for(int i=0;i<5;i++){
   int k=i;TextView t=glyph(ids[i],labels[i],true,()->{
    if(!canEditPdf()||preview==null)return;
    if(k==0){intake.enabled=false;select=!select;styleSelect();board.invalidate();if(select&&board.hits.isEmpty())msg("未识别出可选内容，可添加文字或图片");}
    if(k==1)input("",s->{if(!s.isEmpty())mark(s,null);});
    if(k==2)startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),5);
    if(k==3)mark(null,null);
    if(k==4)layers();
   });cell(footer,t);
   if(k==0||k==4)cell(footer,toolHelp(k==0));
  }
  styleSelect();
 }
 View toolHelp(boolean picking){
  String name=picking?"选择":"图层";
  TextView help=new TextView(this){
   final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
   protected void onDraw(Canvas canvas){
    super.onDraw(canvas);
    float x=getWidth()/2f,y=getHeight()/2f;
    pen.setColor(blue());pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(dp(3)/2f);
    canvas.drawCircle(x,y,dp(9),pen);
    pen.setStyle(Paint.Style.FILL);pen.setTextSize(dp(13));pen.setTypeface(Typeface.DEFAULT_BOLD);
    pen.setTextAlign(Paint.Align.CENTER);canvas.drawText("?",x,y-(pen.ascent()+pen.descent())/2,pen);
   }
  };
  help.setMinHeight(dp(52));help.setContentDescription(name+"使用教程");help.setTooltipText(name+"使用教程");
  touch(help,0,24);
  help.setOnClickListener(v->{
   LinearLayout body=box(1);body.setPadding(dp(20),dp(12),dp(20),dp(4));
   TextView flow=label(picking?"选择  →  点原文  →  预览":"图层  →  点一项  →  修改",15);
   flow.setGravity(Gravity.CENTER);flow.setBackground(round(tint(),16));flow.setTextColor(blue());flow.setMinHeight(dp(54));body.addView(flow,-1,-2);
   body.addView(label(picking?"点「选择」，再点页面上可选的文字。修改后先看预览，确认无误再替换。\n\n扫描件或照片里的文字，请用「识别」取词。再次点「选择」可退出。":"点「图层」查看本页用纸页添加的内容。点文字或图片可重新编辑，点手写笔迹可删除整组。\n\n原始 PDF 的内容不会列在这里。",16),-1,-2);
   new PaperSheet().setTitle(name+"怎么用").setView(body).setPositiveButton("知道了",null).show();
  });
  return help;
 }
 void styleSelect(){
  TextView first=(TextView)footer.getChildAt(0);first.setSelected(select);color(first,select?blue():ink());touch(first,select?tint():0,25);
 }
 void pickHit(Board.Hit hit){
  if(!canEditPdf())return;if(hit.layer)remake(copy,page,hit.id,hit.value,hit.meta);
  else input(hit.value,s->{if(!s.equals(hit.value))safeReplacement(hit,s);});
 }
 void safeReplacement(Board.Hit hit,String replacement){
  if(busy)return;
  final File source=copy;final int token=version,pg=page;busy=true;
  work.execute(()->{
   File candidate=new File(getCacheDir(),"candidate-"+UUID.randomUUID()+".pdf");
   try{
    PaperPdfEdit.preview(source,pg,hit,replacement,candidate);
    runOnUiThread(()->{
     if(version!=token){candidate.delete();return;}
     busy=false;new PaperSheet().setTitle("预览通过：确认替换").setMessage(hit.value+" → "+replacement)
      .setNegativeButton("取消",(d,i)->candidate.delete()).setOnCancelListener(d->candidate.delete())
      .setPositiveButton("确认",(d,i)->{if(version!=token){candidate.delete();return;}temps.add(candidate);publishPdf(candidate,()->{undo.push(source);redo.clear();copy=candidate;dirty=true;render();});}).show();
    });
   }catch(Exception e){candidate.delete();runOnUiThread(()->{if(version==token){busy=false;new PaperSheet().setTitle("原版替换未通过").setMessage("字体或排版可能影响邻近内容，原件未改变。").setNegativeButton("取消",null).setPositiveButton("另建可重排副本",(d,i)->reflowCopy()).show();}});}
  });
 }
 void render(){
  if(pdfDraft!=null&&pausedDraft==null)prefs.edit().putInt(pdfDraft.position,page).apply();
  preview=null;editing=false;hidden=false;busy=false;intake.pageChanged();
  LinearLayout l=screen(true);int token=version,index=page;File f=copy;
  header=box(0);header.setPadding(dp(2),0,dp(2),0);narrow(l,header,720,4);
  header.addView(glyph("back","返回首页",false,this::leave));
  LinearLayout names=box(1);TextView n=label(title,16);n.setTypeface(Typeface.DEFAULT_BOLD);truncate(n);n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);n.setPadding(0,0,0,0);names.addView(n);
  TextView state=label(dirty?"已存本机":pausedDraft!=null?"原件":"PDF",12);state.setPadding(0,0,0,0);state.setTextColor(gray());saveStatus=state;if(dirty||pausedDraft!=null)names.addView(state);cell(header,names);
  initBoard(l);l.removeView(board);
  historyButtons(header);if(pausedDraft!=null||undo.isEmpty()&&redo.isEmpty()){backStep.setVisibility(View.GONE);nextStep.setVisibility(View.GONE);}TextView save=glyph("save","导出 PDF",false,()->{if(!busy)export();});color(save,blue());if(dirty)header.addView(save);else if(pausedDraft!=null)header.addView(action("返回编辑稿",this::switchPdfView));
  Reading.brightness(this,getWindow());
  header.addView(glyph("layers","阅读设置与连续滚动",false,()->{if(preview!=null&&!busy)Reading.options(this,getWindow(),copy,page,count,this::navigate,()->board.invalidate());}));
  header.addView(glyph("more","更多",false,()->popup(dirty?"编辑稿":"原始文件",dirty?new String[]{"跳至页码","放弃本机修改"}:new String[]{"跳至页码","待校对选区","批量识别","设置选区方式","AI 筛选","AI 识别 / 结果"},i->{
   if(busy)return;
   if(dirty){if(i==0)jump();else discardPdfDraft();return;}
   if(i==0)jump();if(i==1)intake.review();if(i==2)intake.batch();if(i==3)intake.selectionOptions();if(i==4)PaperModelAi.show(this);if(i==5)intake.recognitionAI();
  })));
  readerRow=box(0);fill(l,readerRow);
  pageRail=Reading.directory(this,count,this::navigate);readerRow.addView(pageRail,dp(110),-1);
  pageRail.setVisibility(wide()?View.VISIBLE:View.GONE);Reading.locate(pageRail,page);
  readerRow.addView(board,new LinearLayout.LayoutParams(0,-1,1));
  pageText=new PageText(this);readerRow.addView(pageText);
  tabletReviewPane=box(1);tabletReviewPane.setBackground(round(sheet(),18));tabletReviewPane.setPadding(dp(12),dp(8),dp(12),dp(8));tabletReviewPane.setContentDescription("原件与选区校对并排面板");readerRow.addView(tabletReviewPane,new LinearLayout.LayoutParams(dp(340),-1));setTabletReviewVisible();if(tabletReviewOpen&&tabletReviewAvailable())intake.populateTabletReview();
  LinearLayout nav=box(0);pageBar=nav;nav.setGravity(Gravity.CENTER);floating(nav);narrow(l,nav,520,6);
  TextView prev=glyph("back","上一页",false,()->turn(-1)),next=glyph("next","下一页",false,()->turn(1));
  prev.setEnabled(page>0);next.setEnabled(page+1<count);prev.setAlpha(page>0?1:.23f);next.setAlpha(page+1<count?1:.23f);
  nav.addView(prev);TextView pages=action((page+1)+" / "+count,this::jump);pages.setTextColor(ink());pages.setTextSize(15);pages.setPadding(0,0,0,0);pages.setMinHeight(dp(48));pages.setContentDescription("第 "+(page+1)+" 页，共 "+count+" 页，跳转页码");pages.setTypeface(Typeface.DEFAULT_BOLD);cell(nav,pages);nav.addView(next);
  previousPage=prev;nextPage=next;pageCount=pages;
  View split=new View(this);split.setBackgroundColor(gray());split.setAlpha(.24f);nav.addView(split,1,dp(20));

  nav.addView(glyph("minus","缩小",false,()->boardZoom(.8f)),dp(48),dp(48));
  TextView fit=zoomKey("复位","适合窗口",()->boardZoom(0));fit.setSingleLine();fit.setAutoSizeTextTypeUniformWithConfiguration(12,18,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
  nav.addView(fit,dp(48),dp(48));
  nav.addView(glyph("plus","放大",false,()->boardZoom(1.25f)),dp(48),dp(48));
  selectionPreview=label("",14);selectionPreview.setTextColor(blue());truncate(selectionPreview);selectionPreview.setVisibility(View.GONE);
  selectionPreview.setGravity(Gravity.CENTER_VERTICAL);selectionPreview.setMaxWidth(dp(280));selectionPreview.setPadding(0,0,dp(8),0);
  narrow(l,selectionPreview,520,12);
  tools(l);
  LinearLayout recognitionBar=box(0);recognitionRow=recognitionBar;narrow(l,recognitionBar,520,8);intake.bar();
  int firstSerial=navSerial;
  pagesWorker.execute(()->{
   try(PdfRenderer pdf=reader(f);PdfRenderer.Page p=pdf.openPage(index)){
    float s=2400f/Math.max(p.getWidth(),p.getHeight());
    Bitmap b=Bitmap.createBitmap(Math.max(1,Math.round(p.getWidth()*s)),Math.max(1,Math.round(p.getHeight()*s)),Bitmap.Config.ARGB_8888);
    b.eraseColor(Color.WHITE);p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
    int bitmapWidth=b.getWidth(),bitmapHeight=b.getHeight();
    runOnUiThread(()->{if(token==version&&firstSerial==navSerial){preview=b;board.setPage(b);warm(f,index,firstSerial,1);intake.loadInk();if(intake.enabled)intake.load();if(intake.pendingHighlight!=null&&intake.pendingPage==index){try{intake.setAnchorHighlight(new org.json.JSONObject(intake.pendingHighlight));intake.pendingHighlight=null;board.invalidate();}catch(Exception ignored){}}}else b.recycle();});
    if(!work.isShutdown())work.execute(()->{try{
     List<Board.Hit> targets=Board.index(f,index,bitmapWidth,bitmapHeight);
     runOnUiThread(()->{if(token==version){board.hits=targets;board.invalidate();}});
    }catch(Exception|OutOfMemoryError ignored){}});
   }catch(Exception|OutOfMemoryError e){runOnUiThread(()->{if(version==token&&preview==null)msg("此页渲染失败");});}
  });
 }
 void retype(){
  Board b=board;input(b.text,s->{if(board==b&&!s.isEmpty()){b.text=s;b.invalidate();}});
 }
 void input(String value,java.util.function.Consumer<String> fn){input(value,value.isEmpty()?"添加文字":"修改文字","输入文字",fn);}
 void input(String value,String caption,String hint,java.util.function.Consumer<String> fn){
  Dialog dialog=new Dialog(this);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
  LinearLayout l=box(1);l.setBackground(round(sheet(),24));l.setPadding(dp(12),dp(8),dp(12),dp(20));
  EditText field=new EditText(this);field.setHint(hint);field.setTextColor(ink());field.setHintTextColor(gray());field.setText(value);field.setSingleLine();field.setImeOptions(6);field.setTextSize(18);
  field.setSelectAllOnFocus(true);field.setBackground(round(bg(),13));field.setPadding(dp(14),dp(12),dp(14),dp(12));
  LinearLayout row=box(0);row.addView(action("取消",dialog::dismiss));TextView t=label(caption,16);t.setTypeface(Typeface.DEFAULT_BOLD);t.setGravity(Gravity.CENTER);cell(row,t);
  Runnable done=()->{dialog.dismiss();fn.accept(field.getText().toString());};
  row.addView(action("完成",done));l.addView(row,-1,-2);gap(l,8);l.addView(field,-1,-2);
  field.setOnEditorActionListener((v,i,e)->{done.run();return true;});dialog.setContentView(l);
  Window w=dialog.getWindow();w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));w.setGravity(Gravity.BOTTOM);w.setDimAmount(.18f);
  w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  field.requestFocus();dialog.show();w.setLayout(Math.min(dp(520),getResources().getDisplayMetrics().widthPixels-dp(16)),-2);
 }
 void jump(){
  if(busy)return;
  EditText e=new EditText(this);e.setContentDescription("跳转页码");e.setHint("1 – "+count);e.setInputType(2);
  new PaperSheet().setTitle("跳转到页码").setView(e).setPositiveButton("跳转",(d,i)->{
   try{int p=Integer.parseInt(e.getText().toString());if(p>0&&p<=count){navigate(p-1);}else msg("页码超出范围");}catch(Exception ex){msg("请输入页码");}
  }).show();
 }
 boolean dirty,editing;
 final ArrayDeque<File> undo=new ArrayDeque<>();
 final ArrayList<File> temps=new ArrayList<>();
 Bitmap preview;
 void leave(){if(busy)return;
  if(editing){editing=false;render();return;}
  home();
 }
 File exportSource;
 void export(){
  exportSource=copy;
  if(intake.available()&&!intake.original.equals(copy))msg("导出编辑稿，原件笔迹单独保留");
  startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
    .setType("application/pdf").putExtra(Intent.EXTRA_TITLE,title.replaceFirst("(?i)\\.pdf$","")+"-编辑.pdf"),4);
 }
 void save(Uri uri){
  if(uri.equals(current)){msg("请选择新的文件名");return;}
  File f=copy;final String sourceVersion=intake.available()&&intake.original.equals(f)?intake.versionId:null;
  work.execute(()->{
   File snapshot=f;
   try{
    if(sourceVersion!=null)snapshot=PaperAnnotationExport.snapshot(this,intake.store,sourceVersion,f);
    try(InputStream in=new FileInputStream(snapshot);OutputStream out=cr.openOutputStream(uri,"wt")){
     byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
    }
    runOnUiThread(()->{if(isDestroyed())return;msg("已导出 PDF");});
   }catch(Exception|OutOfMemoryError ex){runOnUiThread(()->msg("导出失败，请选择其他位置"));}finally{if(snapshot!=null&&!snapshot.equals(f))snapshot.delete();}
  });
 }
 interface Edit{void apply(File src,int p,File dest)throws Exception;}
 void change(Edit job){if(!canEditPdf())return;busy=true;intake.enabled=false;intake.inkActive=false;intake.ink=null;intake.highlight.clear();
  File old=copy;int p=page;int token=++version;final PdfDraft draft=pdfDraft;if(saveStatus!=null)saveStatus.setText("正在保存…");
  work.execute(()->{
   try{
    File next=File.createTempFile("edit",".pdf",getCacheDir());temps.add(next);
    job.apply(old,p,next);
    try(PdfRenderer pdf=reader(next);PdfRenderer.Page check=pdf.openPage(p)){
     if(check.getWidth()<1)throw new IOException();
    }
    draft.save(next);
    runOnUiThread(()->{if(token==version){redo.clear();undo.push(old);copy=next;dirty=true;editing=false;render();}});
   }catch(Exception|OutOfMemoryError e){android.util.Log.w("PaperEdit","Save failed: "+e.getClass().getSimpleName());runOnUiThread(()->{if(token==version){busy=false;if(saveStatus!=null)saveStatus.setText("未保存");msg("修改未保存，请检查可用空间、字体或文件权限。上一版已保留");}});}
  });
 }
 TextView selectionPreview;
 void layers(){
  int token=version,p=page;File f=copy;
  work.execute(()->{
   try{
    org.json.JSONArray arr=Engine.layers(f,p);String[] names=new String[arr.length()];
    for(int i=0;i<names.length;i++){
     org.json.JSONObject o=arr.getJSONObject(i);
     names[i]=(i+1)+"  "+(o.has("text")?o.getString("text"):o.optString("kind").equals("ink")?"手写笔迹":"图片");
    }
    runOnUiThread(()->{
     if(version!=token)return;
     if(names.length==0){msg("本页还没有纸页图层");return;}
     popup("本页图层",names,id->{
      org.json.JSONObject o=arr.optJSONObject(id);
      boolean ink="ink".equals(o.optString("kind"));
      if(ink)popup("手写笔迹",new String[]{"删除本组笔迹"},k->change((src,n,out)->Engine.remove(src,n,id,out)));
      else remake(f,p,id,o.has("text")?o.optString("text"):null,o);
     });
    });
   }catch(Exception e){runOnUiThread(()->msg("无法读取图层"));} 
  });
 }
 void remake(File f,int p,int id,String value,org.json.JSONObject o){
  int token=version;
  work.execute(()->{
   try{
    File bg=File.createTempFile("paperbg",".pdf",getCacheDir());temps.add(bg);
    Engine.remove(f,p,id,bg);Bitmap picture=value==null?Engine.picture(f,p,id):null;
    try(PdfRenderer pdf=reader(bg);PdfRenderer.Page pg=pdf.openPage(p)){
     float s=2400f/Math.max(pg.getWidth(),pg.getHeight());
     Bitmap b=Bitmap.createBitmap(Math.max(1,Math.round(s*pg.getWidth())),Math.max(1,Math.round(s*pg.getHeight())),Bitmap.Config.ARGB_8888);
     b.eraseColor(Color.WHITE);pg.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
     runOnUiThread(()->{if(token==version){preview=b;mark(value,picture,bg,o);}});
    }
   }catch(Exception|OutOfMemoryError e){runOnUiThread(()->msg("无法编辑该图层"));}
  });
 }
 void lines(){
  int v=version,p=page;File f=copy;
  work.execute(()->{
   try{
    java.util.List<Board.Hit> visual=new java.util.ArrayList<>();
    for(Board.Hit hit:Board.index(f,p,1,1))if(!hit.layer)visual.add(hit);
    String[] a=new String[visual.size()];for(int i=0;i<a.length;i++)a[i]=visual.get(i).value;
    runOnUiThread(()->{
     if(version!=v)return;
     if(a.length==0){new PaperSheet().setTitle("无安全的原版文字定位").setMessage("可新建可重排副本进行连续编辑，原件不会改动。").setNegativeButton("取消",null).setPositiveButton("可重排副本",(d,i)->reflowCopy()).show();return;}
     popup("选择本页视觉文字行",a,i->{if(v==version){Board.Hit selection=visual.get(i);input(selection.value,s->safeReplacement(selection,s));}});
    });
   }catch(Exception|OutOfMemoryError e){runOnUiThread(()->msg("本页不支持直接改字"));}
  });
 }
 void openSourceAnchor(org.json.JSONObject anchor){
  if(busy)return;
  final String vid=anchor.optString("version_id");final int pg=anchor.optInt("page",-1);
  if(vid.isEmpty()||pg<0){msg("来源定位不完整，未跳转");return;}
  final boolean resume=anchor.optBoolean("resume");final String savedAnchor=resume?null:anchor.toString();
  final int start=version;
  work.execute(()->{
   try{
    org.json.JSONObject v=intake.store.getVersion(vid);File f=intake.displayFile(v,null);
    int n,rot;try(PdfRenderer pdf=reader(f)){n=pdf.getPageCount();if(pg>=n)throw new IOException();}
    try(com.tom_roush.pdfbox.pdmodel.PDDocument doc=com.tom_roush.pdfbox.pdmodel.PDDocument.load(f)){rot=doc.getPage(pg).getRotation();}
    PdfDraft draft=new PdfDraft(this,v.getString("workspace_id"),v.getString("uri"),vid);
    File found=null;boolean failed=false;
    try{found=loadDraft(draft,n);}catch(Exception e){failed=true;}
    final File saved=found;final boolean unavailable=failed;
    runOnUiThread(()->{
     if(start!=version)return;
     try{
      pdfDraft=draft;pausedDraft=saved;draftUnavailable=unavailable;
      intake.clearDocument();intake.bind(v);getSharedPreferences("paper_library",MODE_PRIVATE).edit().putLong("organize:"+intake.workspace()+":"+intake.versionId+":recent",System.currentTimeMillis()).apply();intake.original=f;intake.rotation=rot;intake.pendingHighlight=savedAnchor;intake.pendingPage=pg;
      current=Uri.parse(v.getString("uri"));copy=f;title=v.getString("name");count=n;page=pg;dirty=false;
      if(resume){page=Math.max(0,Math.min(n-1,prefs.getInt(draft.position,0)));if(saved!=null){copy=saved;dirty=true;pausedDraft=null;}}editing=false;select=false;undo.clear();redo.clear();render();
     }catch(Exception e){msg("无法打开该版本原件");}
    });
   }catch(Exception e){runOnUiThread(()->msg("原件不可用或校验失败，未替换成其他同名文件"));}
  });
 }
 void knowledge(){new LibraryPanel().show();}
 void pendingLibrary(){msg("请返回识别页重新生成 PDF");}

 void appearance(){
  popup("外观",new String[]{"默认主题 · 跟随系统","自定义主题"},i->{
   if(i==0){appearancePrefs().edit().clear().apply();recreate();}else customAppearance();
  });
 }
 void customAppearance(){
  int mode=appearancePrefs().getInt("mode",0);
  String[] options={"跟随系统","浅色","深色","自定义强调色","导入外部配色","恢复默认配色"};
  options[mode]+="  ✓";
  popup("自定义主题",options,i->{
   if(i<3){appearancePrefs().edit().putInt("mode",i).apply();recreate();}
   else if(i==3)popup("强调色",new String[]{"陶土","松绿","靛蓝"},k->applyColors(new int[]{0xffa34427,0xff286453,0xff425792}[k],new int[]{0xfff1a78c,0xff93d5bc,0xffaabbff}[k]));
   else if(i==4)new PaperSheet().setTitle("导入 JSON 配色").setMessage("分别指定浅色和深色模式下的强调色，例如\n{\"light\":\"#286453\",\"dark\":\"#93D5BC\"}")
    .setPositiveButton("选择文件",(d,k)->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),873)).setNegativeButton("取消",null).show();
   else applyColors(0xffa34427,0xfff1a78c);
  });
 }
 int accent(String hex,boolean night){
  if(!hex.matches("#[0-9a-fA-F]{6}"))throw new IllegalArgumentException();
  int color=Color.parseColor(hex);
  for(int background:new int[]{night?0xff262624:0xfffaf9f5,night?0xff323230:0xfffffefa,night?0xff391606:Color.WHITE})
   if(androidx.core.graphics.ColorUtils.calculateContrast(color,background)<4.5)throw new IllegalArgumentException();
  return color;
 }
 void applyColors(int light,int night){
  appearancePrefs().edit().putInt("light",light).putInt("night",night).apply();recreate();
 }
 protected void onResume(){super.onResume();cachePaused=false;BookLink.visible=this;AiConnectionService.observer=liveAi;if(BookLink.keys(this).hasToken()&&!"revoked".equals(AiConnectionService.phase)&&!AiConnectionService.resumeConnection())BookLink.connect(this,null,false,false);aiTick.run();}
 protected void onPause(){if(mediaPlayer!=null)mediaPlayer.pause();aiClock.removeCallbacks(aiTick);if(AiConnectionService.observer==liveAi)AiConnectionService.observer=null;if(BookLink.visible==this)BookLink.visible=null;super.onPause();}
 void libraryGrant(File dir){
  if(BookLink.keys(this).hasToken()){BookLink.connect(this,null,true,false);return;}
  pairSheet(null);
 }
 void pairSheet(String error){
  File dir=composerRoot();
  new PaperSheet().setTitle("连接 AI")
   .setMessage((error==null?"":error+"\n\n")+"首次复制会连接中继并生成专属地址。粘贴到可信的 AI 客户端即可添加 MCP。默认所有知识库私密，中继可见授权内容。")
   .setPositiveButton("复制 MCP 地址",(d,i)->{
    msg("正在获取 MCP 地址…");
    BookLink.connect(this,"https://paper.wordrelay.dpdns.org:8445",true,false,true);
   }).setNeutralButton("知识库权限",(d,i)->libraryGrant(dir,null)).setNegativeButton("取消",null).show();
 }
 void copyMcp(String endpoint){
    ClipData clip=ClipData.newPlainText("Paper MCP",endpoint);PersistableBundle extras=new PersistableBundle();
    extras.putBoolean("android.content.extra.IS_SENSITIVE",true);clip.getDescription().setExtras(extras);
    getSystemService(ClipboardManager.class).setPrimaryClip(clip);msg("已复制，请仅交给可信 Agent");
 }
 void aiPanel(String endpoint){
  Dialog dialog=new Dialog(this);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
  LinearLayout body=box(1);body.setPadding(dp(18),dp(10),dp(18),dp(14));body.setBackground(round(sheet(),20));
  TextView heading=label("连接 AI",22);heading.setAccessibilityHeading(true);body.addView(heading);
  TextView status=label(AiConnectionService.status,15);status.setTextColor(blue());status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(status,-1,-2);
  TextView hint=label("只把地址交给可信的 AI。你可以随时调整每个知识库的权限，无需更换地址。",14);hint.setTextColor(gray());hint.setLineSpacing(dp(3),1);body.addView(hint,-1,-2);gap(body,10);
  TextView copyLink=action("复制 MCP 地址",()->copyMcp(endpoint));primary(copyLink);body.addView(copyLink,-1,-2);gap(body,6);
  body.addView(label("授权管理",17));
  body.addView(action("一键全局授权",()->AiAccess.grantAll(this)),-1,-2);
  body.addView(action("工作区管理权限",()->Spaces.toggle(this)),-1,-2);
  body.addView(action("知识库管理权限",()->new LibraryMenu(this).permission()),-1,-2);
  body.addView(action("知识库权限",()->libraryGrant(composerRoot(),null)),-1,-2);
  body.addView(action("AI 操作记录",()->AiLog.show(this)),-1,-2);
  body.addView(label("后台运行",17));
  if(!getSystemService(android.app.NotificationManager.class).areNotificationsEnabled())
   body.addView(action("开启后台确认通知",()->{try{startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName()));}catch(RuntimeException e){msg("请在系统设置中打开通知");}}),-1,-2);
  body.addView(action("重新连接",()->{
    status.setText("正在连接");
    if(!AiConnectionService.retry())BookLink.connect(this,null,false,false);
  }),-1,-2);

  body.addView(action("后台连接与电池优化",()->new PaperSheet().setTitle("后台连接")
    .setMessage("锁屏后经常掉线时，可在系统电池优化中将纸页设为不受限制。这可能增加耗电。")
    .setPositiveButton("打开设置",(d,i)->{
      try{startActivity(getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())?new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS):new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,Uri.parse("package:"+getPackageName())));}
      catch(RuntimeException e){msg("请在系统设置中打开纸页的电池选项");}
    }).setNegativeButton("取消",null).show()),-1,-2);
  View rule=new View(this);rule.setBackgroundColor(gray());rule.setAlpha(.2f);body.addView(rule,-1,1);
  TextView unlink=action("解除配对",()->new PaperSheet().setTitle("解除配对？").setMessage("原地址将失效，所有知识库恢复私密。")
    .setPositiveButton("解除配对",(x,j)->{
     dialog.dismiss();BookLink.grants(this).edit().clear().apply();AiConnectionService.resetGrants();
     stopService(new Intent(this,AiConnectionService.class));BookLink.connect(this,null,false,true);
    }).setNegativeButton("取消",null).show());unlink.setTextColor(red());body.addView(unlink,-1,-2);
  body.addView(action("完成",dialog::dismiss),-1,-2);
  aiInfo=status;status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);updateAi();
  dialog.setOnDismissListener(d->{if(aiInfo==status)aiInfo=null;});
  showSheet(dialog,body);
  if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0&&!prefs.getBoolean("ai_notification_asked",false)){
   prefs.edit().putBoolean("ai_notification_asked",true).apply();
   requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},872);
  }
 }
 void libraryGrant(File dir,String scope){

  if(scope==null){
   try{TreeSet<String> names=PaperEditor.Document.libraryNames(dir);
    if(dir.getAbsolutePath().equals(BookLink.grants(this).getString("root",""))){
     Catalog catalog=new Catalog(dir);
     for(String key:BookLink.grants(this).getAll().keySet())if(key.startsWith("book:")){
      String name=key.substring(5);
      if(catalog.find(name)==null)names.add(name);
     }
    }
    if(names.isEmpty()){msg("暂无可授权的知识库，请在首页新建");return;}
    String[] options=names.toArray(new String[0]);
    String[] labels=options.clone();
    for(int j=0;j<labels.length;j++)labels[j]+=" · "+AiAccess.mode(BookLink.grants(this),dir,options[j]);
    popup("知识库权限",labels,i->libraryGrant(dir,options[i]));
   }catch(Exception e){msg("读取失败");}return;
  }


  SharedPreferences p=BookLink.grants(this);
  String previous=p.getString("root","");
  boolean same=dir.getAbsolutePath().equals(previous);
  final String grantBookId;
  try{grantBookId=Catalog.requireActive(dir,scope);}
  catch(Exception stale){msg("知识库已变化，请重新选择");return;}
  String[] modes=BookLink.MODES.clone();
  int selected=same?p.getInt("book:"+scope,0):0;
  if(selected>=0&&selected<modes.length)modes[selected]+=" · 当前";
  popup("「"+scope+"」· AI 权限",modes,i->{
    Runnable save=()->saveBookGrant(dir,scope,grantBookId,previous,selected,i);
    if(i>0&&!same&&!previous.isEmpty()){
     new PaperSheet().setTitle("切换 AI 授权工作区？")
      .setMessage("原工作区的知识库授权和管理权限将被撤销。当前工作区的「"+scope+"」将设为“"+BookLink.MODES[i]+"”。")
      .setPositiveButton("切换并授权",(d,k)->save.run()).setNegativeButton("取消",null).show();
    }else save.run();
  });
 }
 void saveBookGrant(File dir,String scope,String grantBookId,String previous,int selected,int mode){
  if(isDestroyed()||!dir.equals(composerRoot()))return;
  SharedPreferences p=BookLink.grants(this);
  boolean same=dir.getAbsolutePath().equals(previous);
  synchronized(PaperEditor.class){
    if(!previous.equals(p.getString("root",""))||(same&&selected!=p.getInt("book:"+scope,0))){
     msg("授权已变化，请重新选择");return;
    }
    try{if(!grantBookId.equals(Catalog.requireActive(dir,scope)))throw new IOException();}
    catch(Exception unavailable){msg("知识库已变化，请重新选择");return;}
    if(mode!=selected){
     SharedPreferences.Editor e=p.edit();
     if(!same)e.clear();
     e.putString("root",dir.getAbsolutePath());
     if(mode==0)e.remove("book:"+scope);else e.putInt("book:"+scope,mode);
     e.putString("upload_epoch",UUID.randomUUID().toString()).apply();
     AiConnectionService.resetGrants();
    }
  }
  refreshLibraries();msg(scope+" · "+BookLink.MODES[mode]);
 }
 boolean confirmBook(Mcp.Library l,String summary,String body)throws Exception{return confirmBook(l,summary,body,90000);}
 boolean confirmBook(Mcp.Library l,String summary,String body,long waitMs)throws Exception{
   AiLog.phase="等待确认";CountDownLatch done=new CountDownLatch(1);boolean[] yes={false};
   Dialog[] box={null};
   runOnUiThread(()->{
    if(BookLink.visible!=this||l.revoked||isFinishing()||done.getCount()==0){done.countDown();return;}
    box[0]=new PaperSheet().setTitle(summary).setMessage(body)
     .setPositiveButton("仅允许这一次",(d,i)->yes[0]=true).setNegativeButton("拒绝",null)
     .setOnDismissListener(d->done.countDown()).show();
   });
   try{return done.await(waitMs,TimeUnit.MILLISECONDS)&&yes[0]&&!l.revoked;}
   finally{done.countDown();runOnUiThread(()->{if(box[0]!=null)box[0].dismiss();});}

 }
 void reflowCopy(){
  if(copy==null||busy)return;
  File file=copy;int index=page, token=version;
  work.execute(()->{
   try{
    String md;
    try(com.tom_roush.pdfbox.pdmodel.PDDocument doc=com.tom_roush.pdfbox.pdmodel.PDDocument.load(file)){md=new com.tom_roush.pdfbox.text.PDFTextStripper().getText(doc);}
    final String text=md;
    runOnUiThread(()->{if(token==version)openComposer(title.replaceFirst("(?i)\\.pdf$","")+"-重排",text);});
   }catch(Exception e){runOnUiThread(()->msg("无法读取文档文字，请使用识别模式或粘贴原文"));}
  });
 }
 File composerRoot(){return composerRoot(intake.workspace());}
 File composerRoot(String workspace){return new File(new File(getFilesDir(),"composer"),workspace);}
 private void openComposer(String name,String md){try{PaperEditor.openDocument(this,PaperEditor.Document.newDraft(composerRoot(),name,md),()->{},this::exportComposer,this::showComposerSources);}catch(Exception ex){msg("创建草稿失败");}}
 void pdfActions(PaperEditor.Document doc){
  popup("已入知识库 · PDF 和 Markdown",new String[]{"导出 PDF","导出 Markdown","编辑全文","同步到文件夹","合并外部文字","附件","打开知识库"},i->{
   if(i==2)PaperEditor.openDocument(this,doc,()->{},this::exportComposer,this::showComposerSources);
   else if(i==5)MediaPanel.open(this,doc);else if(i==4)popup("选择修改后的文件",new String[]{"Markdown 源文件","PDF 可定位文字"},k->SourceMerge.pick(this,doc,k==1));else if(i<4)exportComposer(doc,new String[]{"pdf","md","","sync"}[i]);else knowledge();
  });
 }
 private void composerLibrary(){knowledge();}
 void showComposerSources(PaperEditor.Document doc,String blockId){
  try{org.json.JSONArray a=doc.getSources(intake.store,blockId);if(a.length()==0){msg("该行没有来源");return;}String[] labels=new String[a.length()];for(int i=0;i<labels.length;i++){org.json.JSONObject o=a.getJSONObject(i);labels[i]=(o.optJSONObject("version")==null?o.optString("name","原件"):o.optJSONObject("version").optString("name","原件"))+" · 第 "+(o.optInt("page",-1)+1)+" 页";}
   if(a.length()==1&&a.getJSONObject(0).has("version_id")){openSourceAnchor(a.getJSONObject(0));return;}popup("选择来源",labels,i->openSourceAnchor(a.optJSONObject(i)));
  }catch(Exception e){msg("来源不可用");}
 }
 void exportComposer(PaperEditor.Document doc,String kind){
  if("sync".equals(kind)||"sync-status".equals(kind)){
   Uri dest=root;String saved=prefs.getString("paper_sync_tree:"+doc.id,"");if(!saved.isEmpty())dest=Uri.parse(saved);
   if(dest==null){if("sync-status".equals(kind)){try{showSyncResult(PaperSync.readStatus(doc));}catch(Exception e){msg("尚未建立同步");}return;}
    pendingSyncDoc=doc;pendingSyncKind=kind;Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(pick,11);return;
   }
   syncComposer(doc,kind,dest);return;
  }
  String filename;
  try{filename=getSharedPreferences("paper_library",MODE_PRIVATE).getString("organize:"+doc.directory.getParentFile().getName()+":pdf-"+doc.id+":name",doc.get().optString("title","未命名页面")).trim().replace('/','_').replace('\\','_');}
  catch(Exception error){msg("页面已变化，请重新打开");return;}
  if(filename.isEmpty())filename="未命名页面";
  editorExport=doc;editorKind=kind;String mime="md".equals(kind)?"text/markdown":"bundle".equals(kind)?"application/zip":"application/pdf";
  startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE,filename+"."+("bundle".equals(kind)?"zip":kind)),7);
 }
 void syncComposer(PaperEditor.Document doc,String kind,Uri tree){
  boolean inspect="sync-status".equals(kind);
  msg(inspect?"正在验证已发布版本…":"正在同步页面与附件…");
  work.execute(()->{try{
   org.json.JSONObject state=inspect?PaperSync.inspect(this,tree,doc):PaperSync.sync(this,tree,doc);
   runOnUiThread(()->showSyncResult(state));
  }catch(Exception e){runOnUiThread(()->msg("同步失败，旧版本保留，可重新授权后重试"));}
  });
 }
 void showSyncResult(org.json.JSONObject state){
  String status=state.optString("state","not_synced"),message=state.optString("message","");
  String label="complete".equals(status)?"完成":("conflict".equals(status)?"存在冲突，双方版本已保留":("pending".equals(status)?"尚未完成":("failed".equals(status)?"失败，旧版本保留":"未同步")));
  new PaperSheet().setTitle("同步状态："+label).setMessage("本机版本 "+state.optLong("local_revision",-1)+"\n已发布版本 "+state.optLong("published_revision",-1)+"\n"+message).setPositiveButton("关闭",null).show();
 }
 PaperEditor.Document pendingSyncDoc;String pendingSyncKind;
 PaperEditor.Document editorExport;String editorKind="pdf";
 void photo(Uri u){
  int v=version;
  work.execute(()->{
   try{
    Bitmap b=ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr,u),(decoder,info,s)->{
     decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
     decoder.setTargetSampleSize(Math.max(1,Math.max(info.getSize().getWidth(),info.getSize().getHeight())/1200));
    });
    runOnUiThread(()->{if(v==version&&preview!=null)mark(null,b);});
   }catch(Exception|OutOfMemoryError e){runOnUiThread(()->msg("图片读取失败"));}
  });
 }
 void mark(String text,Bitmap photo){mark(text,photo,copy,new org.json.JSONObject());}
 void mark(String text,Bitmap photo,File base,org.json.JSONObject meta){
  intake.enabled=false;intake.inkActive=false;intake.highlight.clear();editing=true;hidden=false;background=base;LinearLayout l=screen();LinearLayout top=box(0);l.addView(top);
  initBoard(l);Board b=board;b.paper=preview;b.pen=text==null&&photo==null;b.text=text;b.photo=photo;
  b.x=(float)meta.optDouble("x",.12);b.y=(float)meta.optDouble("y",.32);b.size=(float)meta.optDouble("size",1);b.color=meta.optInt("color",b.pen?0xffde3830:0xff171a20);
  top.addView(action("取消",this::leave));
  TextView name=label(b.pen?"画笔":text!=null?"文字":"图片",17);name.setTypeface(Typeface.DEFAULT_BOLD);name.setGravity(Gravity.CENTER);truncate(name);cell(top,name);saveStatus=name;
  if(b.pen)historyButtons(top);
  TextView done=action("完成",()->{if(!busy)b.finish();});primary(done);top.addView(done);
  TextView hint=label(b.pen?"单指书写，双指缩放":"拖动选框移动，拖右下角缩放",13);hint.setGravity(Gravity.CENTER);hint.setTextColor(gray());l.addView(hint,-1,-2);
  LinearLayout controls=dock(l);
  if(!b.pen){
   if(text!=null)cell(controls,glyph("text","改字",true,this::retype));
   cell(controls,glyph("minus","缩小",true,()->{b.size=Math.max(.2f,b.size*.85f);b.invalidate();}));
   cell(controls,glyph("plus","放大",true,()->{b.size=Math.min(3,b.size*1.15f);b.invalidate();}));
   if(text!=null)cell(controls,glyph("pen","颜色",true,()->popup("文字颜色",new String[]{"黑色","蓝色","红色","绿色","白色"},i->{b.color=new int[]{0xff171a20,0xff005ed0,0xffda3026,0xff007c58,Color.WHITE}[i];b.invalidate();})));
   if(base!=copy){
    TextView del=glyph("delete","删除",true,()->change((f,i,out)->{try(FileInputStream in=new FileInputStream(base);FileOutputStream dest=new FileOutputStream(out)){byte[] buf=new byte[8192];int n;while((n=in.read(buf))>0)dest.write(buf,0,n);}}));
    color(del,red());cell(controls,del);
   }
  }else{
   int[] palette={0xff171a20,0xff005ed0,0xffde3830,0xff007c58,0x89ffcd00};
   for(int i=0;i<palette.length;i++){
    int c=palette[i];TextView swatch=action("●",()->{
     b.color=c;for(int j=0;j<controls.getChildCount();j++){View child=controls.getChildAt(j);child.setSelected(palette[j]==c);touch(child,palette[j]==c?tint():0,25);}
    });
    swatch.setTextSize(23);swatch.setPadding(0,0,0,0);swatch.setContentDescription(new String[]{"黑笔","蓝笔","红笔","绿笔","荧光笔"}[i]);swatch.setTextColor(c|0xff000000);
    swatch.setSelected(c==b.color);touch(swatch,c==b.color?tint():0,25);cell(controls,swatch);
   }
  }
 }
 public void onBackPressed(){if(intake!=null&&intake.enabled){if(intake.hasSelection())intake.cancelSelection();else intake.toggle();return;}if(hidden&&board!=null)toggleBars();else if(select&&!editing&&current!=null&&preview!=null){select=false;styleSelect();board.invalidate();}else if(current!=null)leave();else super.onBackPressed();}
 protected void onDestroy(){navSerial++;pagesWorker.shutdownNow();nearby.evictAll();if(intake!=null){intake.hideBubble();intake.closeReviewSheet();}version++;work.execute(()->{for(File f:temps)f.delete();new File(getCacheDir(),session+".pdf").delete();});work.shutdown();super.onDestroy();}
}


