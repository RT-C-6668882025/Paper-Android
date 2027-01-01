package studio.paper.workspace;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.view.*;
import android.widget.*;
import android.text.format.Formatter;
import androidx.media3.common.*;
import androidx.media3.datasource.FileDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.ui.PlayerView;
import java.util.*;
import java.io.*;
import org.json.*;
import static studio.paper.workspace.Mcp.obj;

/** Local attachment management. Imported bytes never leave the app unless explicitly exported. */
final class MediaPanel {
 final Home h;
 final PaperEditor.Document doc;
 final Mcp.Library lib;
 Dialog panelDialog;JSONObject selected;
 long revision;
 static final int PICK=9271,SAVE=9272;
 MediaPanel(Home home,PaperEditor.Document d)throws Exception{
  h=home;doc=d;
  lib=new Mcp.Library(d.directory.getParentFile(),true,h.getSharedPreferences("paper_library",0),PaperEditor.Document.libraryName(d.get()));
 }
 static void open(Home h,PaperEditor.Document d){
  try{new MediaPanel(h,d).show();}catch(Exception e){h.msg("无法读取页面附件");}
 }
 static void choosePage(Home h){
  Shelf shelf=h.activeShelf;
  if(shelf==null){h.msg("请稍候，书架正在加载");return;}
  List<Shelf.Entry> pages=h.chosenBook==null?shelf.all:shelf.books.get(h.chosenBook);
  if(!shelf.workspace.equals(h.intake.workspace())){h.refreshLibraries();return;}
  if(pages==null||pages.isEmpty()){
   h.new PaperSheet().setTitle("暂无可添加附件的页面").setMessage("附件保存在页面中。创建页面后将继续选择文件。")
    .setPositiveButton("新建页面并继续",(d,k)->{if(shelf==h.activeShelf)h.createPage(true);})
    .setNegativeButton("取消",null).show();return;
  }
  String[] names=new String[pages.size()];
  for(int i=0;i<names.length;i++){Shelf.Entry e=pages.get(i);names[i]=e.book+" › "+shelf.path(e);}
  h.popup("选择附件所属页面",names,i->{
   try{
    if(!shelf.workspace.equals(h.intake.workspace()))return;
    attachTo(h,PaperEditor.Document.existing(h.composerRoot(shelf.workspace),pages.get(i).id));
   }catch(Exception e){h.msg("页面已变化，请刷新");}
  });
 }
 static void attachTo(Home h,PaperEditor.Document doc){
  try{
   if(!doc.directory.getParentFile().equals(h.composerRoot()))return;
   MediaPanel panel=new MediaPanel(h,doc);panel.revision=doc.revision();panel.pick();
  }catch(Exception e){h.msg("页面已变化，请刷新");}
 }
 void pick(){
  h.mediaPanel=this;
  h.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),PICK);
 }
 boolean visible(){return !h.isDestroyed()&&!h.isFinishing();}
 String details(JSONObject m){return Formatter.formatFileSize(h,m.optLong("byte_count"))+"  ·  "+m.optString("mime");}
 void show(){
  if(!visible())return;
  try{
   JSONObject d=lib.existing(doc.id).get();revision=d.getLong("revision");
   JSONArray entries=MediaStoreApi.media(d);
   if(panelDialog!=null&&panelDialog.isShowing())panelDialog.dismiss();
   Dialog dialog=new Dialog(h);panelDialog=dialog;dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
   LinearLayout panel=h.box(1);panel.setBackground(h.round(h.sheet(),20));panel.setPadding(h.dp(16),h.dp(12),h.dp(16),h.dp(14));
   TextView title=h.label("附件  ·  "+entries.length(),21);title.setTypeface(h.serif());title.setAccessibilityHeading(true);panel.addView(title);
   TextView caption=h.label(lib.scope+" › "+lib.displayTitle(d),14);caption.setTextColor(h.gray());h.truncate(caption);panel.addView(caption);
   if(entries.length()==0)panel.addView(h.label("可添加图片、音频、视频和其他文件。每个文件最多 256 MiB。",15));
   for(int i=0;i<entries.length();i++){
    JSONObject m=entries.getJSONObject(i);
    panel.addView(h.hairline(),-1,1);
    LinearLayout row=h.box(0);h.touch(row,0,10);row.setPadding(0,h.dp(4),0,h.dp(4));row.setFocusable(true);
    LinearLayout labels=h.box(1);TextView label=h.label(m.getString("filename"),16);h.truncate(label);labels.addView(label);
    TextView info=h.label(details(m),13);info.setPadding(h.dp(12),0,h.dp(4),h.dp(8));info.setTextColor(h.gray());h.truncate(info);labels.addView(info);h.cell(row,labels);
    row.setOnClickListener(v->{dialog.dismiss();preview(m);});
    row.addView(h.glyph("more","管理 "+m.optString("filename"),false,()->{dialog.dismiss();options(m);}),h.dp(48),h.dp(48));
    panel.addView(row,-1,-2);
   }
   h.gap(panel,12);TextView add=h.action("＋  添加附件",()->{dialog.dismiss();pick();});h.primary(add);panel.addView(add,-1,-2);
   panel.addView(h.action("完成",dialog::dismiss),-1,-2);h.showSheet(dialog,panel);
  }catch(Exception e){h.msg("无法打开附件列表");}
 }
 void options(JSONObject m){
  ArrayList<String> options=new ArrayList<>(Arrays.asList("预览","导出原文件","重命名","移除附件"));
  if(m.has("preview"))options.add("插入正文");
  h.popup(m.optString("filename"),options.toArray(new String[0]),i->{
   if(i==0)preview(m);
   else if(i==1)save(m);
   else if(i==2)h.input(m.optString("filename"),"重命名","保留文件扩展名",name->edit(m,"rename",name,-1));
   else if(i==3)h.popup("从此页移除？历史版本仍保留原件",new String[]{"确认移除"},k->edit(m,"remove","",-1));
   else position(m);
  });
 }
 void position(JSONObject m){
  try{
   JSONArray blocks=doc.get().getJSONArray("blocks");
   String[] targets=new String[blocks.length()+1];targets[0]="插入到开头";
   for(int j=0;j<blocks.length();j++){
    String value=blocks.getJSONObject(j).optString("text");
    targets[j+1]=(j+1)+" · "+(value.isEmpty()?"空行":value.substring(0,Math.min(26,value.length())))+" 之后";
   }
   h.popup("选择图片位置",targets,k->edit(m,"insert","",k));
  }catch(Exception e){h.msg("无法定位插入位置");}
 }
 void save(JSONObject m){
  selected=m;h.mediaPanel=this;
  h.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(m.optString("mime")).putExtra(Intent.EXTRA_TITLE,m.optString("filename")),SAVE);
 }
 void edit(JSONObject m,String action,String name,int index){
  h.work.execute(()->{
   try{done(MediaStoreApi.commit(lib,doc,obj("document_id",doc.id,"expected_revision",revision,"operation_id",UUID.randomUUID().toString(),"media_id",m.getString("media_id"),"action",action,"filename",name,"index",index),null));}
   catch(Exception e){error("操作失败，请检查文件名、原扩展名和页面状态");}
  });
 }
 void done(JSONObject result){
  h.runOnUiThread(()->{
   if(!visible())return;
   if(result.optInt("changed_count")!=1)h.msg(result.optString("reason").equals("image_in_use")?"图片仍在正文中，请先移除引用":"页面或草稿已变化，未覆盖原文");
   else h.refreshLibraries();
   show();
  });
 }
 void error(String message){h.runOnUiThread(()->{if(visible())h.msg(message);});}
 void result(int request,Uri uri){
  if(!doc.directory.getParentFile().equals(h.composerRoot())){h.msg("工作区已切换，请重新选择页面");return;}
  h.msg(request==PICK?"正在保存到本机…":"正在导出原文件…");
  h.work.execute(()->{
   File tmp=null;
   try{
    if(request==SAVE){
     File file=MediaStoreApi.payload(doc,selected);
     if(!PaperSync.sha(file).equals(selected.getString("sha256")))throw new IOException();
     try(InputStream in=new FileInputStream(file);OutputStream out=h.cr.openOutputStream(uri,"wt")){PaperSync.copy(in,out);}
     error("已导出原文件");return;
    }
    String name=MediaStoreApi.filename(h.name(uri));tmp=File.createTempFile("media-",".part",h.getCacheDir());
    try(InputStream in=h.cr.openInputStream(uri)){MediaStoreApi.store(in,tmp);}
    done(MediaStoreApi.commit(lib,doc,obj("document_id",doc.id,"expected_revision",revision,"operation_id",UUID.randomUUID().toString(),"filename",name,"byte_count",tmp.length(),"sha256",PaperSync.sha(tmp),"index",-1),tmp));
   }catch(Exception e){error(request==PICK?"未添加，请检查文件格式、名称和大小（上限 256 MiB）":"导出失败，请检查目标位置");}
   finally{if(tmp!=null)tmp.delete();}
  });
 }
 void preview(JSONObject m){
  try{
   String type=m.getString("mime");File file=MediaStoreApi.payload(doc,m);
   LinearLayout root=h.box(1);root.setBackgroundColor(h.bg());LinearLayout top=h.box(0);
   Dialog dialog=PaperEditor.full(h,root);
   top.addView(h.glyph("back","返回附件",false,dialog::dismiss),h.dp(48),h.dp(52));
   TextView title=h.label(m.getString("filename"),17);h.truncate(title);h.cell(top,title);
   top.addView(h.action("导出",()->save(m)));root.addView(top,-1,-2);
   dialog.setOnDismissListener(v->{if(visible())show();});
   if(type.startsWith("audio/")||type.startsWith("video/")){
    PlayerView playerView=new PlayerView(h);h.fill(root,playerView);
    ExoPlayer player=new ExoPlayer.Builder(h).build();
    dialog.setOnDismissListener(v->{if(h.mediaPlayer==player)h.mediaPlayer=null;playerView.setPlayer(null);player.release();if(visible())show();});
    h.mediaPlayer=player;playerView.setPlayer(player);
    playerView.setControllerShowTimeoutMs(type.startsWith("audio/")?0:3500);
    player.addListener(new Player.Listener(){@Override public void onPlayerError(PlaybackException ex){h.msg("此设备无法播放该格式，可导出原件");}});
    MediaItem item=new MediaItem.Builder().setUri(Uri.fromFile(file)).setMimeType(type).build();
    player.setMediaSource(new ProgressiveMediaSource.Factory(FileDataSource::new).createMediaSource(item));
    player.prepare();playerView.showController();
   }else if(type.startsWith("image/")||type.equals("application/pdf")){
    ImageView image=new ImageView(h);image.setScaleType(ImageView.ScaleType.FIT_CENTER);image.setContentDescription(m.getString("filename"));h.fill(root,image);
    if(type.startsWith("image/")){
     h.work.execute(()->{try{Bitmap b=MediaFiles.sample(file,2800);h.runOnUiThread(()->{if(dialog.isShowing())image.setImageBitmap(b);else b.recycle();});}catch(Exception e){error("图片无法预览");}});
    }else{
     LinearLayout controls=h.box(0);int[] page={0},count={1};TextView pos=h.label("",15);pos.setGravity(Gravity.CENTER);
     Runnable render=()->{int n=page[0];h.work.execute(()->{
      try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer pdf=new PdfRenderer(fd);PdfRenderer.Page p=pdf.openPage(n)){
       float scale=2000f/Math.max(p.getWidth(),p.getHeight());Bitmap b=Bitmap.createBitmap(Math.max(1,Math.round(scale*p.getWidth())),Math.max(1,Math.round(scale*p.getHeight())),Bitmap.Config.ARGB_8888);
       b.eraseColor(Color.WHITE);p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);int total=pdf.getPageCount();
       h.runOnUiThread(()->{if(dialog.isShowing()&&page[0]==n){count[0]=total;image.setImageBitmap(b);pos.setText((n+1)+" / "+total);}else b.recycle();});
      }catch(Exception e){error("PDF 无法预览");}
     });};
     controls.addView(h.action("上一页",()->{if(page[0]>0){page[0]--;render.run();}}));h.cell(controls,pos);
     controls.addView(h.action("下一页",()->{if(page[0]+1<count[0]){page[0]++;render.run();}}));root.addView(controls,-1,-2);render.run();
    }
   }else{
    TextView text=h.label(details(m)+"\n\n此格式可导出后打开。",16);h.fill(root,h.scrollForm(text));
    if(type.startsWith("text/")||type.equals("application/json"))h.work.execute(()->{
     try(InputStream in=new FileInputStream(file)){byte[] buf=new byte[65536];int n=in.read(buf);String preview=new String(buf,0,Math.max(n,0),"UTF-8");h.runOnUiThread(()->text.setText(preview+(file.length()>n?"\n… 预览已截断":"")));}catch(IOException e){error("无法预览");}
    });
   }
  }catch(Exception e){h.msg("暂时无法预览，请导出原文件");}
 }
}
