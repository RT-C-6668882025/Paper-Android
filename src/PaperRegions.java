package studio.paper.workspace;

import ai.onnxruntime.*;
import android.graphics.Bitmap;
import android.graphics.RectF;
import java.io.*;
import java.nio.FloatBuffer;
import java.util.*;

/** PP-DocLayout-S (PicoDet export), input/output contract documented in DEVELOPMENT.md. */
final class PaperRegions {
 static volatile android.content.res.AssetManager assets;
 private static OrtSession session;
 private static synchronized OrtSession model(OrtEnvironment env)throws Exception{
  if(session==null){
   byte[] bytes=new byte[4917852];
   try(DataInputStream in=new DataInputStream(assets.open("pp_doclayout_s.onnx"));
       OrtSession.SessionOptions options=new OrtSession.SessionOptions()){
    in.readFully(bytes);
    options.setIntraOpNumThreads(2);
    session=env.createSession(bytes,options);
   }
  }
  return session;
 }
 static final class Region{
  final int type;final RectF box;final float score;
  Region(int t,RectF b,float s){type=t;box=b;score=s;}
 }
 static List<Region> infer(Bitmap source,int rotation)throws Exception{
  final int n=480,area=n*n;
  Bitmap small=Bitmap.createScaledBitmap(source,n,n,true);
  int[] pixels=new int[area];
  try{small.getPixels(pixels,0,n,0,0,n,n);}finally{if(small!=source)small.recycle();}
  float[] data=new float[area*3];
  for(int i=0;i<area;i++){
   int c=pixels[i];
   data[i]=(((c>>16)&255)/255f-.485f)/.229f;
   data[area+i]=(((c>>8)&255)/255f-.456f)/.224f;
   data[area*2+i]=((c&255)/255f-.406f)/.225f;
  }
  OrtEnvironment env=OrtEnvironment.getEnvironment();
  OrtSession net=model(env);
  try(OnnxTensor image=OnnxTensor.createTensor(env,FloatBuffer.wrap(data),new long[]{1,3,n,n});
      OnnxTensor scale=OnnxTensor.createTensor(env,new float[][]{{1,1}})){
   Map<String,OnnxTensor> inputs=new HashMap<>();inputs.put("image",image);inputs.put("scale_factor",scale);
   try(OrtSession.Result outputs=net.run(inputs)){
    float[][] boxes=null;int count=-1;
    for(int i=0;i<outputs.size();i++){
     Object v=outputs.get(i).getValue();
     if(v instanceof float[][])boxes=(float[][])v;
     else if(v instanceof Number)count=((Number)v).intValue();
     else if(v instanceof long[])count=(int)((long[])v)[0];
     else if(v instanceof int[])count=((int[])v)[0];
    }
    if(boxes==null||count<0||count>boxes.length)throw new IOException("Unexpected PP-DocLayout output");
    List<Region> result=new ArrayList<>();
    for(int i=0;i<count;i++){
     float[] a=boxes[i];if(a.length!=6||a[1]<.3f)continue;
     RectF r=new RectF(a[2]/n,a[3]/n,a[4]/n,a[5]/n);
     if(r.intersect(0,0,1,1))result.add(new Region((int)a[0],PaperRecognition.toCanonical(r,rotation),a[1]));
    }
    return result;
   }
  }
 }
 static boolean apply(List<Region> regions,List<PaperRecognition.Word> words){
  boolean table=false;
  for(Region r:regions)if(r.type==8)table=true;
  for(PaperRecognition.Word w:words){
   float score=0;int best=-1;
   for(int i=0;i<regions.size();i++){
    Region r=regions.get(i);
    if(r.type!=0&&r.type!=11&&r.type!=2&&r.type!=4&&r.type!=5)continue;
    if(r.score>score&&r.box.contains(w.rect.centerX(),w.rect.centerY())){best=i;score=r.score;}
   }
   if(best>=0){
    int type=regions.get(best).type;
    w.sourceBlock=(type==0||type==11?"heading:":"text:")+best;
   }
  }
  return table;
 }
}
