package studio.paper.workspace;
import android.graphics.*;
import java.util.*;

/** Bounded alternate OCR image; source image is never changed. */
final class PaperImage implements AutoCloseable {
 static final int MAX_SIDE=2048;
 static int limit(){return Runtime.getRuntime().maxMemory()>=256L*1024*1024?MAX_SIDE:1600;}
 final Bitmap bitmap;
 final Matrix inverse; // alternate normalized coordinates -> rendered source normalized coordinates
 final boolean owned,perspective,shadows;
 final String note;
 PaperImage(Bitmap b,Matrix inverse,boolean owned,boolean perspective,boolean shadows,String note){
  bitmap=b;this.inverse=inverse;this.owned=owned;this.perspective=perspective;this.shadows=shadows;this.note=note;
 }
 static PaperImage raw(Bitmap source){
  if(source==null)throw new IllegalArgumentException("missing source image");
  Bitmap b=bounded(source);
  return new PaperImage(b,new Matrix(),b!=source,false,false,"direct");
 }
 private static Bitmap bounded(Bitmap source){
  float f=Math.min(1,limit()/(float)Math.max(source.getWidth(),source.getHeight()));
  return f<1?Bitmap.createScaledBitmap(source,Math.max(1,Math.round(source.getWidth()*f)),Math.max(1,Math.round(source.getHeight()*f)),true):source;
 }
 PointF map(float x,float y){float[] p={x,y};inverse.mapPoints(p);return new PointF(p[0],p[1]);}
 float[] transform(){float[] a=new float[9];inverse.getValues(a);return a;}
 @Override public void close(){if(owned&&!bitmap.isRecycled())bitmap.recycle();}
 static PaperImage alternate(Bitmap source){
  try(PaperImage reduced=raw(source)){
   Bitmap base=reduced.bitmap;
   float[] quad=detectPaperQuad(base);
   try(PaperImage warped=quad==null?null:warp(base,quad);
       PaperVision cv=new PaperVision(warped==null?base:warped.bitmap)){
    return new PaperImage(cv.normalize(),warped==null?new Matrix():new Matrix(warped.inverse),
      true,warped!=null,true,warped==null?"opencv-background":"opencv-quad+background");
   }
  }
 }
 static float[] detectPaperQuad(Bitmap source){
  try(PaperVision cv=new PaperVision(source)){return cv.quad();}
 }
 static boolean valid(float[] q){
  if(q==null||q.length!=8)return false;
  double area=0;
  for(int i=0;i<4;i++){
   int j=(i+1)%4,k=(i+2)%4;
   float x=q[2*i],y=q[2*i+1];
   if(!Float.isFinite(x)||!Float.isFinite(y)||x<0||x>1||y<0||y>1)return false;
   float ax=q[2*j]-x,ay=q[2*j+1]-y,bx=q[2*k]-q[2*j],by=q[2*k+1]-q[2*j+1];
   if(Math.hypot(ax,ay)<.3f||ax*by-ay*bx<.035f)return false;
   area+=x*q[2*j+1]-y*q[2*j];
  }
  return area*.5>=.3&&area*.5<=.95;
 }
 /** Explicitly supplied source quad also supported after validation. */
 static PaperImage warp(Bitmap source,float[] sourceQuad){
  if(!valid(sourceQuad))return null;
  Matrix fromSrc=new Matrix(),inverse=new Matrix();
  float[] rect={0,0,1,0,1,1,0,1};
  if(!fromSrc.setPolyToPoly(sourceQuad,0,rect,0,4)||!fromSrc.invert(inverse))return null;
  // Check calibrated reprojection both corners and interior before trusting it.
  float[] points=sourceQuad.clone();fromSrc.mapPoints(points);
  for(int i=0;i<8;i++)if(!Float.isFinite(points[i])||Math.abs(points[i]-rect[i])>.001f)return null;
  float[] center={.5f,.5f};inverse.mapPoints(center);
  if(!Float.isFinite(center[0])||!Float.isFinite(center[1])||center[0]<0||center[0]>1||center[1]<0||center[1]>1)return null;
  int sw=source.getWidth(),sh=source.getHeight();
  float ww=Math.max(Math.abs(sourceQuad[2]-sourceQuad[0]),Math.abs(sourceQuad[4]-sourceQuad[6]))*sw;
  float hh=Math.max(Math.abs(sourceQuad[7]-sourceQuad[1]),Math.abs(sourceQuad[5]-sourceQuad[3]))*sh;
  float scale=Math.min(1,limit()/Math.max(ww,hh));
  int w=Math.max(1,Math.round(ww*scale)),h=Math.max(1,Math.round(hh*scale));
  Bitmap out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);out.eraseColor(Color.WHITE);
  Matrix draw=new Matrix();draw.setScale(1f/sw,1f/sh);draw.postConcat(fromSrc);draw.postScale(w,h);
  Canvas canvas=new Canvas(out);canvas.drawBitmap(source,draw,new Paint(Paint.FILTER_BITMAP_FLAG));
  return new PaperImage(out,inverse,true,true,false,"validated-page-quad");
 }
}
