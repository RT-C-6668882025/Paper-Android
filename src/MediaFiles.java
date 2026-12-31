package studio.paper.workspace;
import android.graphics.*;
import java.io.*;
final class MediaFiles {
 static Bitmap sample(File file,int max)throws IOException{
  BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
  BitmapFactory.decodeFile(file.getPath(),opts);
  if(opts.outWidth<1||opts.outHeight<1||opts.outWidth>65536||opts.outHeight>65536)throw new IOException("图片格式无效");
  opts.inJustDecodeBounds=false;opts.inSampleSize=1;
  while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>max)opts.inSampleSize*=2;
  Bitmap b=BitmapFactory.decodeFile(file.getPath(),opts);if(b==null)throw new IOException("无法解码图片");return b;
 }
}
