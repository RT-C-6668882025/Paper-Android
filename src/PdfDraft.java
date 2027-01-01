package studio.paper.workspace;

import android.content.Context;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** One private snapshot per workspace, source URI and immutable imported version. */
final class PdfDraft {
 private final File file;
 final String position;
 private long revision;
 private boolean loaded;
 PdfDraft(Context context,String workspace,String uri,String version){
  String key=UUID.nameUUIDFromBytes((workspace+"\n"+uri+"\n"+version).getBytes(StandardCharsets.UTF_8)).toString();
  file=new File(new File(context.getNoBackupFilesDir(),"pdf-drafts"),key+".pdf");
  position="pdf-page:"+key;
 }
 private long revision()throws Exception{return file.exists()?Os.stat(file.getPath()).st_ino:0;}
 private static void copy(File source,File dest)throws IOException{
  try(FileInputStream in=new FileInputStream(source);FileOutputStream out=new FileOutputStream(dest)){
   byte[] bytes=new byte[65536];int n;
   while((n=in.read(bytes))!=-1)out.write(bytes,0,n);
   out.getFD().sync();
  }
 }
 File restore(Context context,int pages)throws Exception{
  synchronized(PdfDraft.class){
   revision=revision();loaded=true;
   if(revision==0)return null;
   // Use a separate working file: undo must not point to a replaceable snapshot.
   File working=File.createTempFile("resume-",".pdf",context.getCacheDir());
   boolean ok=false;
   try{
    copy(file,working);
    try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(working,ParcelFileDescriptor.MODE_READ_ONLY);
        PdfRenderer pdf=new PdfRenderer(fd)){
     if(pdf.getPageCount()!=pages)throw new IOException("Page count mismatch");
    }
    ok=true;return working;
   }finally{if(!ok)working.delete();}
  }
 }
 void save(File edited)throws Exception{
  synchronized(PdfDraft.class){
   if(!loaded||revision!=revision())throw new IOException("Draft changed");
   if(edited==null){
    if(revision!=0&&!file.delete())throw new IOException("Cannot remove draft");
    revision=0;return;
   }
   File dir=file.getParentFile();
   if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Draft storage unavailable");
   File next=File.createTempFile("pending-",".tmp",dir);
   try{
    copy(edited,next);
    long inode=Os.stat(next.getPath()).st_ino;
    Os.rename(next.getPath(),file.getPath());
    revision=inode;
   }finally{next.delete();}
  }
 }
}
