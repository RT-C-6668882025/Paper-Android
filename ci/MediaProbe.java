package studio.paper.workspace;
import android.graphics.*;
import android.util.Base64;
import org.json.*;
import java.util.*;
import java.io.*;
import static studio.paper.workspace.Mcp.obj;

final class MediaProbe{
 static void expect(boolean valid){if(!valid)throw new AssertionError("attachment contract");}
 static byte[] png()throws Exception{
  Bitmap b=Bitmap.createBitmap(640,220,Bitmap.Config.ARGB_8888);
  Canvas c=new Canvas(b);c.drawColor(0xfff6f3ef);
  Paint p=new Paint(3);p.setColor(0xff2d625a);p.setStrokeWidth(6);
  c.drawLine(76,168,565,168,p);c.drawLine(76,30,76,168,p);
  p.setColor(0xffb44a27);for(int i=0;i<450;i++)c.drawCircle(82+i,145-(i*i/1800f),3,p);
  ByteArrayOutputStream out=new ByteArrayOutputStream();b.compress(Bitmap.CompressFormat.PNG,100,out);b.recycle();return out.toByteArray();
 }
 static byte[] wav(){
  java.nio.ByteBuffer buf=java.nio.ByteBuffer.allocate(16044).order(java.nio.ByteOrder.LITTLE_ENDIAN);
  buf.putInt(0x46464952).putInt(16036).putInt(0x45564157).putInt(0x20746d66).putInt(16).putShort((short)1).putShort((short)1).putInt(8000).putInt(16000).putShort((short)2).putShort((short)16).putInt(0x61746164).putInt(16000);
  return buf.array();
 }
 static String attach(Mcp.Library l,String doc,String filename,byte[] bytes,int index)throws Exception{
  String id=UUID.randomUUID().toString();
  JSONObject a=obj("upload_id",id,"document_id",doc,"operation_id",id,"offset",0,"data",Base64.encodeToString(bytes,2));
  expect(MediaStoreApi.run(l,"write_media_chunk",a).getLong("next_offset")==bytes.length);
  expect(MediaStoreApi.run(l,"write_media_chunk",a).getLong("next_offset")==bytes.length);
  JSONObject b=obj("upload_id",id,"document_id",doc,"expected_revision",l.existing(doc).revision(),"operation_id","f"+id,"filename",filename,"byte_count",bytes.length,"index",index,"sha256","bad");
  expect(MediaStoreApi.run(l,"finish_media",b).getString("status").equals("conflict"));
  b.put("sha256",PaperSync.sha(bytes));
  JSONObject result=MediaStoreApi.run(l,"finish_media",b);
  expect(result.getInt("changed_count")==1);String media=result.getString("media_id");
  JSONObject read=MediaStoreApi.run(l,"read_media_chunk",obj("document_id",doc,"media_id",media,"offset",0));
  expect(Arrays.equals(bytes,Base64.decode(read.getString("data"),2)));return media;
 }
 static void run(android.content.Context ctx)throws Exception{
  File dir=new File(ctx.getCacheDir(),"attachment-"+UUID.randomUUID());expect(dir.mkdirs());
  Mcp.Library l=new Mcp.Library(dir,true,null,"物理");l.textApi.staging=new File(dir,"staged");
  String doc=l.call("create_document",obj("book","物理","title","运动学","content","位移和时间","operation_id","kin")).getString("document_id");
  attach(l,doc,"示意图.png",png(),1);String audio=attach(l,doc,"录音.wav",wav(),-1);
  PaperEditor.Document d=l.existing(doc);expect(d.markdown().contains("assets/p-"));
  expect(MediaStoreApi.media(d.get()).length()==2);
  try{MediaStoreApi.run(new Mcp.Library(dir,false,null,"其他"),"read_media_chunk",obj("document_id",doc,"media_id",audio,"offset",0));throw new AssertionError("cross book");}catch(SecurityException expected){}
  ByteArrayOutputStream bundle=new ByteArrayOutputStream();d.exportBundle(bundle);int binaries=0;
  try(java.util.zip.ZipInputStream z=new java.util.zip.ZipInputStream(new ByteArrayInputStream(bundle.toByteArray()))){java.util.zip.ZipEntry e;while((e=z.getNextEntry())!=null)if(e.getName().endsWith(".bin"))binaries++;}
  expect(binaries==2);
  MediaStoreApi.run(l,"edit_media",obj("document_id",doc,"media_id",audio,"operation_id","rm","action","remove","expected_revision",d.revision()));
  expect(MediaStoreApi.media(d.get()).length()==1);
 }
}
