package studio.paper.workspace;
import app.cash.zipline.QuickJs;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import java.io.*;
import java.net.URLDecoder;
import org.json.JSONObject;
import com.caverock.androidsvg.SVG;

/** No host bindings or network access. Only the bundled program is evaluated. */
final class OfflineMarkup implements Closeable {
 private QuickJs js;
 private final File assets;
 OfflineMarkup(File assets){this.assets=assets;}
 private void init()throws Exception{
  if(js!=null)return;
  try(InputStream in=PaperEditor.Renderer.resources.open("rich/render.js")){
   String script=new String(PaperModelClient.readBounded(in,12000000),"UTF-8");
   js=QuickJs.create();js.setMemoryLimit(96L*1024*1024);
   js.evaluate("globalThis.console={warn:()=>{},error:()=>{},log:()=>{}};globalThis.setTimeout=()=>0;globalThis.clearTimeout=()=>{};"+script,"rich.js");
  }catch(Exception e){close();throw e;}
 }
 String call(String fn,String s,String arg)throws Exception{
  if(!fn.equals("formula")&&!fn.equals("highlight")&&!fn.equals("inline"))throw new IllegalArgumentException();
  init();String input=JSONObject.quote(s).replace("\u2028","\\u2028").replace("\u2029","\\u2029");
  return (String)js.evaluate(fn+"("+input+","+JSONObject.quote(arg)+")","content.js");
 }
 Drawable formula(String tex,int size)throws Exception{
  if(tex.length()>4096)throw new IOException("公式过长");
  String xml=call("formula",tex,"");
  SVG svg=SVG.getFromString(xml);
  float width=svg.getDocumentWidth(),height=svg.getDocumentHeight();
  if(!(width>0&&height>0)||xml.contains("data-mjx-error"))throw new IOException("无法识别公式");
  float scale=Math.min(size/16f,Math.min(1450f/width,960f/height));
  int w=Math.max(1,(int)Math.ceil(width*scale)),h=Math.max(1,(int)Math.ceil(height*scale));
  svg.setDocumentWidth((float)w);svg.setDocumentHeight((float)h);
  PictureDrawable d=new PictureDrawable(svg.renderToPicture(w,h));d.setBounds(0,0,w,h);return d;
 }
 CharSequence text(String raw,int size,boolean code,String language)throws Exception{
  if(raw.length()>12000)return raw;
  String html=call(code?"highlight":"inline",raw,language);
  boolean[] failed={false};
  Spanned formatted=Html.fromHtml(html,Html.FROM_HTML_MODE_COMPACT,url->{
   try{
    if(url.startsWith("math:"))return formula(URLDecoder.decode(url.substring(5),"UTF-8"),size);
    if(url.matches("assets/[A-Za-z0-9_-]+[.]png")){
     Bitmap bitmap=MediaFiles.sample(new File(assets,url.substring(7)),1500);
     Drawable d=new BitmapDrawable(null,bitmap);
     float f=Math.min(1f,Math.min(1460f/bitmap.getWidth(),1080f/bitmap.getHeight()));
     d.setBounds(0,0,(int)Math.max(1,bitmap.getWidth()*f),(int)Math.max(1,bitmap.getHeight()*f));return d;
    }
   }catch(Exception ignored){}
   failed[0]=true;return null;
  },null);
  return failed[0]?raw:formatted;
 }
 public void close(){if(js!=null){js.close();js=null;}}
}
