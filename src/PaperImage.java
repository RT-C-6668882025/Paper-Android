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
 /** Alternate processing only on enough contrast or a validated four-edge page. */
 static PaperImage alternate(Bitmap source){
  try(PaperImage reduced=raw(source)){
   Bitmap base=reduced.bitmap;
   float[] quad=detectPaperQuad(base);
   PaperImage warped=quad==null?null:warp(base,quad);
   Bitmap input=warped==null?base:warped.bitmap;
   Bitmap enhanced=shadowNormalize(input);
   if(warped==null&&enhanced==null)return null;
   if(warped!=null&&enhanced==null)return warped;
   Matrix inverse=warped==null?new Matrix():new Matrix(warped.inverse);
   if(warped!=null)warped.close();
   return new PaperImage(enhanced,inverse,true,warped!=null,true,warped!=null?"validated-page-quad+shadow-normalization":"shadow-normalization");
  }
 }
 private static int luma(int p){return ((p>>16&255)*30+(p>>8&255)*59+(p&255)*11)/100;}
 /** White sheet on contrasting background only; no guessing if boundaries are unobservable. */
 static float[] detectPaperQuad(Bitmap source){
  int sw=source.getWidth(),sh=source.getHeight();
  float f=Math.min(1,256f/Math.max(sw,sh));
  Bitmap small=f<1?Bitmap.createScaledBitmap(source,Math.max(1,Math.round(sw*f)),Math.max(1,Math.round(sh*f)),true):source;
  try{
   int w=small.getWidth(),h=small.getHeight();if(w<32||h<32)return null;
   int[] a=new int[w*h];small.getPixels(a,0,w,0,0,w,h);
   int[] centers={luma(a[(h/2)*w+w/2]),luma(a[(h/3)*w+w/3]),luma(a[(h*2/3)*w+w*2/3])};
   Arrays.sort(centers);int center=centers[1];
   int border=0,n=0;
   for(int y=0;y<h;y+=Math.max(1,h/15)){border+=luma(a[y*w]);border+=luma(a[y*w+w-1]);n+=2;}
   for(int x=0;x<w;x+=Math.max(1,w/15)){border+=luma(a[x]);border+=luma(a[(h-1)*w+x]);n+=2;}
   border/=n;
   if(center<155||center-border<45)return null;
   int threshold=(int)Math.max(border+22,center-75);
   int[] xs=new int[4],ys=new int[4];float[] extrema={Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE,Float.MAX_VALUE};
   int bright=0;
   for(int y=1;y<h-1;y++)for(int x=1;x<w-1;x++){
    // Reject isolated bright pixels and text glints.
    if(luma(a[y*w+x])<threshold||luma(a[y*w+x-1])<threshold||luma(a[y*w+x+1])<threshold||
      luma(a[(y-1)*w+x])<threshold||luma(a[(y+1)*w+x])<threshold)continue;
    bright++;float u=x/(float)(w-1),v=y/(float)(h-1),sum=u+v,diff=u-v;
    if(sum<extrema[0]){extrema[0]=sum;xs[0]=x;ys[0]=y;}
    if(diff>extrema[1]){extrema[1]=diff;xs[1]=x;ys[1]=y;}
    if(sum>extrema[2]){extrema[2]=sum;xs[2]=x;ys[2]=y;}
    if(diff<extrema[3]){extrema[3]=diff;xs[3]=x;ys[3]=y;}
   }
   if(bright<w*h*.35f||bright>w*h*.93f)return null;
   float[] q=new float[8];for(int i=0;i<4;i++){q[2*i]=xs[i]/(float)(w-1);q[2*i+1]=ys[i]/(float)(h-1);}
   if(!valid(q))return null;
   // Each inferred edge must separate bright interior from dark exterior over
   // most of its middle length; this avoids a rectangle inferred from stray objects.
   for(int i=0;i<4;i++){
    int j=(i+1)%4;float dx=q[2*j]-q[2*i],dy=q[2*j+1]-q[2*i+1],len=(float)Math.hypot(dx,dy);
    float nx=-dy/len*.025f,ny=dx/len*.025f;int yes=0;
    for(int k=1;k<=9;k++){
     float t=k/10f,x=q[2*i]+t*dx,y=q[2*i+1]+t*dy;
     int inside=at(a,w,h,x+nx,y+ny),outside=at(a,w,h,x-nx,y-ny);
     if(inside>=threshold&&inside-outside>=25)yes++;
    }
    if(yes<6)return null;
   }
   return q;
  }finally{if(small!=source)small.recycle();}
 }
 private static int at(int[] pixels,int w,int h,float x,float y){
  int xx=Math.min(w-1,Math.max(0,Math.round(x*(w-1)))),yy=Math.min(h-1,Math.max(0,Math.round(y*(h-1))));
  return luma(pixels[yy*w+xx]);
 }
 /** Validate clockwise image top-left,top-right,bottom-right,bottom-left quadrilateral. */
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
 /** Local 90th-percentile background estimate; no thresholding away pencil marks. */
 static boolean faded(int low,int bg){return bg>=150&&bg-low>=24&&bg-low<=130;}
 static int stretch(int value,int low,int bg){
  float factor=Math.min(3f,210f/Math.max(1,bg-low));
  return Math.max(0,Math.min(255,Math.round(248-(bg-value)*factor)));
 }
 private static Bitmap shadowNormalize(Bitmap source){
  int w=source.getWidth(),h=source.getHeight();
  int[] p=new int[w*h];source.getPixels(p,0,w,0,0,w,h);
  int step=64,nx=(w+step-1)/step,ny=(h+step-1)/step;
  float[] background=new float[nx*ny];float min=255,max=0;
  for(int y=0;y<ny;y++)for(int x=0;x<nx;x++){
   int[] hist=new int[32];int n=0;
   for(int yy=y*step;yy<Math.min(h,(y+1)*step);yy+=2)for(int xx=x*step;xx<Math.min(w,(x+1)*step);xx+=2){hist[luma(p[yy*w+xx])/8]++;n++;}
   int count=0,k=0;for(;k<31;k++){count+=hist[k];if(count>=n*.9f)break;}
   float value=k*8+4;background[y*nx+x]=value;min=Math.min(min,value);max=Math.max(max,value);
  }
  if(max<150||min<35)return null;
  if(max-min<28){
   // Evenly lit but faded print. Estimate foreground from the lower 1% tail.
   int[] levels=new int[256];int samples=0;
   for(int i=0;i<p.length;i+=3){levels[luma(p[i])]++;samples++;}
   int low=0,seen=0;while(low<255&&(seen+=levels[low])*100<samples)low++;
   int bg=Math.round((max+min)/2);
   if(!faded(low,bg))return null;
   for(int i=0;i<p.length;i++){int v=stretch(luma(p[i]),low,bg);p[i]=Color.argb(p[i]>>>24,v,v,v);}
   return Bitmap.createBitmap(p,w,h,Bitmap.Config.ARGB_8888);
  }
  // A twofold gain cap prevents unconstrained amplification of noise.
  for(int y=0;y<h;y++)for(int x=0;x<w;x++){
   float gx=Math.max(0,Math.min(nx-1,x/(float)step-.5f)),gy=Math.max(0,Math.min(ny-1,y/(float)step-.5f));
   int x0=(int)gx,y0=(int)gy,x1=Math.min(nx-1,x0+1),y1=Math.min(ny-1,y0+1);
   float tx=gx-x0,ty=gy-y0,bg=(background[y0*nx+x0]*(1-tx)+background[y0*nx+x1]*tx)*(1-ty)+
       (background[y1*nx+x0]*(1-tx)+background[y1*nx+x1]*tx)*ty;
   float gain=Math.max(1,Math.min(2,230/Math.max(1,bg)));
   int c=p[y*w+x];p[y*w+x]=Color.argb(c>>>24,Math.min(255,Math.round((c>>16&255)*gain)),Math.min(255,Math.round((c>>8&255)*gain)),Math.min(255,Math.round((c&255)*gain)));
  }
  return Bitmap.createBitmap(p,w,h,Bitmap.Config.ARGB_8888);
 }
}

