package studio.paper.workspace;

import android.content.Context;
import android.graphics.Bitmap;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import com.tom_roush.pdfbox.text.PDFTextStripper;

/** T01: identical visual sentence encoded as 1/5/19 independent PDF text runs. */
final class PaperVisualEditProbe {
 static final String ORIGINAL="I want to learn English";
 static final String EDITED="I need to learn English";
 static final String EDITED_AGAIN="I learn English";
 static final String NEIGHBOR="Neighbor content must remain unchanged.";
 static void require(boolean ok,String what){if(!ok)throw new AssertionError("PaperVisualEdit: "+what);}
 static void draw(PDPageContentStream out,String text,float x,float y,PDType1Font font)throws Exception{
  out.beginText();out.setFont(font,12);out.newLineAtOffset(x,y);out.showText(text);out.endText();
 }
 static void fixture(File dst,int runs,boolean mixedFont)throws Exception{
  try(PDDocument pdf=new PDDocument()){
   PDPage page=new PDPage(PDRectangle.LETTER);pdf.addPage(page);
   try(PDPageContentStream out=new PDPageContentStream(pdf,page)){
    draw(out,"Header kept outside selection",60,730,PDType1Font.COURIER);
    // Partition by the 19 non-whitespace glyphs. A separating space is part of the
    // following fragment, never an independently counted whitespace-only operand.
    ArrayList<Integer> ends=new ArrayList<>();ends.add(0);
    for(int j=0;j<ORIGINAL.length();j++)if(!Character.isWhitespace(ORIGINAL.charAt(j)))ends.add(j+1);
    require(ends.size()==20,"19 drawable letters");
    for(int i=0;i<runs;i++){
     int first=ends.get(19*i/runs),last=ends.get(19*(i+1)/runs);
     String fragment=ORIGINAL.substring(first,last);require(!fragment.trim().isEmpty(),"nonempty drawing fragment "+i);
     draw(out,fragment,60+7.2f*first,680,mixedFont&&i==runs-1?PDType1Font.COURIER_BOLD:PDType1Font.COURIER);
    }
    draw(out,NEIGHBOR,60,640,PDType1Font.COURIER);
    out.setStrokingColor(17,90,150);out.setLineWidth(2);out.addRect(54,630,320,21);out.stroke();
   }pdf.save(dst);
  }
 }
 static Board.Hit visual(File pdf,String value)throws Exception{
  Bitmap image=PaperPdfEdit.render(pdf,0);try{
   ArrayList<Board.Hit> equal=new ArrayList<>();StringBuilder all=new StringBuilder();
   for(Board.Hit h:Board.index(pdf,0,image.getWidth(),image.getHeight()))if(!h.layer){all.append(h.value).append(" [").append(h.runIds.size()).append("] / ");if(value.equals(h.value))equal.add(h);}
   require(equal.size()==1,"one visual line selected: "+value+"; actual "+all);
   return equal.get(0);
  }finally{image.recycle();}
 }
 static String extracted(File file)throws Exception{try(PDDocument pdf=PDDocument.load(file)){return new PDFTextStripper().getText(pdf);}}
 static void run(Context context)throws Exception{
  File root=new File(context.getCacheDir(),"visual-edit-"+UUID.randomUUID());require(root.mkdirs(),"test data directory");
  android.graphics.RectF firstBounds=null;
  for(int count:new int[]{1,5,19}){
   File source=new File(root,count+"-source.pdf");fixture(source,count,false);
   byte[] immutable=Files.readAllBytes(source.toPath());
   List<String> rawRuns=Engine.text(source,0,-1,null,null);require(rawRuns.size()==count+2,"actual PDF "+count+" drawing runs + two neighbors");StringBuilder rawSentence=new StringBuilder();for(String run:rawRuns.subList(1,count+1)){require(!run.trim().isEmpty(),"actual nonempty run");rawSentence.append(run);}require(ORIGINAL.equals(rawSentence.toString()),"raw fragments preserve spaces exactly");
   Board.Hit group=visual(source,ORIGINAL);require(group.runIds.size()==count,"visual group covers every drawing run "+count);require(group.value.split(" ").length==5,"exact five-word line "+count);
   List<PaperRecognition.Word> words=PaperRecognition.read(source,0,null,false).select(group.r);ArrayList<String> selectedWords=new ArrayList<>();for(PaperRecognition.Word word:words)selectedWords.add(word.text);require(selectedWords.equals(Arrays.asList("I","want","to","learn","English")),"five individually selectable recognized words: "+selectedWords+" / runs "+count);
   if(firstBounds==null)firstBounds=new android.graphics.RectF(group.r);else require(Math.abs(firstBounds.left-group.r.left)<.001&&Math.abs(firstBounds.right-group.r.right)<.001&&Math.abs(firstBounds.top-group.r.top)<.001,"visual grouping same geometry "+count);
   require(extracted(source).contains(ORIGINAL),"source real extracted sentence "+count);
   File candidate=new File(root,count+"-edit.pdf");
   PaperPdfEdit.Preview preview=PaperPdfEdit.preview(source,0,group,EDITED,candidate);
   require(preview.changedPixels>0&&candidate.isFile(),"rendered safe replacement "+count);
   String text=extracted(candidate);require(text.contains(EDITED)&&!text.contains(ORIGINAL)&&text.contains(NEIGHBOR),"full new sentence and untouched neighbor "+count);
   Board.Hit after=visual(candidate,EDITED);require(after.runIds.size()==1,"new sentence indexed as one continuous line");
   File second=new File(root,count+"-second.pdf");PaperPdfEdit.preview(candidate,0,after,EDITED_AGAIN,second);
   require(extracted(second).contains(EDITED_AGAIN)&&extracted(second).contains(NEIGHBOR),"continuous length-changing edit second pass "+count);
   File overflow=new File(root,count+"-overflow.pdf");boolean rejected=false;
   try{PaperPdfEdit.preview(source,0,group,ORIGINAL+" overflowing outside the selected line",overflow);}catch(java.io.IOException expected){rejected=true;}
   require(rejected&&!overflow.exists(),"overflow rejected by rendered region guard "+count);
   require(Arrays.equals(immutable,Files.readAllBytes(source.toPath())),"immutable original bytes "+count);
  }
  File mixed=new File(root,"mixed.pdf");fixture(mixed,5,true);
  Board.Hit mixedGroup=visual(mixed,ORIGINAL);File refusal=new File(root,"mixed-candidate.pdf");boolean refused=false;
  try{PaperPdfEdit.preview(mixed,0,mixedGroup,EDITED,refusal);}catch(java.io.IOException expected){refused=true;}
  require(refused&&!refusal.exists(),"mixed font exact replacement refused, reflow required");
  // A visual interword gap does not need a literal space in the original stream.
  File gaps=new File(root,"gaps.pdf");try(PDDocument pdf=new PDDocument()){
   PDPage page=new PDPage(PDRectangle.LETTER);pdf.addPage(page);
   try(PDPageContentStream stream=new PDPageContentStream(pdf,page)){draw(stream,"one",60,680,PDType1Font.COURIER);draw(stream,"two",60+7.2f*4,680,PDType1Font.COURIER);}pdf.save(gaps);
  }
  Board.Hit gap=visual(gaps,"one two");require(gap.runIds.size()==2&&gap.runTexts.equals(Arrays.asList("one","two")),"inferred visual space preserves exact raw operands");
  File gapEdit=new File(root,"gaps-edited.pdf");PaperPdfEdit.preview(gaps,0,gap,"one six",gapEdit);require(extracted(gapEdit).contains("one six"),"inferred gap continuous replacement");
 }
}
