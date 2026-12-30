package studio.paper.workspace;

import android.graphics.Bitmap;
import android.graphics.RectF;
import java.util.*;

/** Engine-provided document layout from positioned text and optional rendered page pixels. */
final class PaperLayout {
 static final class Group {
  final String kind,text,joinedText;
  String sourceBlock="";
  final int column;
  final RectF rect;
  final List<String> wordIds;
  Group(String kind,int column,RectF rect,List<String> ids,String text,String joinedText){
   this.kind=kind;this.column=column;this.rect=new RectF(rect);wordIds=Collections.unmodifiableList(new ArrayList<>(ids));this.text=text;this.joinedText=joinedText;
  }
 }
 static final class Cell {
  final int row,column;
  final RectF rect;
  final String text;
  final List<String> wordIds;
  Cell(int row,int column,RectF rect,List<PaperRecognition.Word> words){
   this.row=row;this.column=column;this.rect=new RectF(rect);
   List<String> ids=new ArrayList<>();
   for(PaperRecognition.Word w:words)ids.add(w.id);
   wordIds=Collections.unmodifiableList(ids);text=join(words);
  }
 }
 static final class Table {
  final RectF rect;
  final int rows,columns;
  final List<Cell> cells;
  Table(RectF r,int rows,int columns,List<Cell> cells){
   rect=new RectF(r);this.rows=rows;this.columns=columns;this.cells=Collections.unmodifiableList(new ArrayList<>(cells));
  }
 }
 static final class Analysis {
  final List<PaperRecognition.Word> readingOrder;
  final List<Group> lines,paragraphs;
  final List<Table> tables;
  final List<String> warnings;
  Analysis(List<PaperRecognition.Word> order,List<Group> lines,List<Group> paragraphs,List<Table> tables,List<String> warnings){
   readingOrder=Collections.unmodifiableList(order);this.lines=Collections.unmodifiableList(lines);this.paragraphs=Collections.unmodifiableList(paragraphs);
   this.tables=Collections.unmodifiableList(tables);this.warnings=Collections.unmodifiableList(warnings);
  }
 }
 static final class Row {
  final List<PaperRecognition.Word> words=new ArrayList<>();
  final RectF bounds=new RectF();
  int col;
  void add(PaperRecognition.Word w){if(words.isEmpty())bounds.set(w.rect);else bounds.union(w.rect);words.add(w);}
  String sourceBlock(){
   if(words.isEmpty())return "";
   String key=words.get(0).sourceBlock;
   for(PaperRecognition.Word w:words)if(!key.equals(w.sourceBlock))return "";
   return key;
  }
  Group line(){
   ArrayList<String> ids=new ArrayList<>();
   for(PaperRecognition.Word w:words)ids.add(w.id);
   Group g=new Group("line",col,bounds,ids,join(words),join(words));
   g.sourceBlock=sourceBlock();return g;
  }
 }
 private static boolean han(int ch){return Character.UnicodeScript.of(ch)==Character.UnicodeScript.HAN;}
 private static String join(List<PaperRecognition.Word> words){
  StringBuilder s=new StringBuilder();
  for(PaperRecognition.Word w:words){
   if(w.text.isEmpty())continue;
   int first=w.text.codePointAt(0);
   if(s.length()>0){
    int last=s.codePointBefore(s.length());
    if(!((han(first)&&han(last))||",.;:!?，。；：！？）)]}".indexOf(first)>=0||"（([{".indexOf(last)>=0))s.append(' ');
   }
   s.append(w.text);
  }
  return s.toString();
 }
 private static List<Row> rows(List<PaperRecognition.Word> words){
  // Preserve SDK line boundaries and index order even when the caller shuffled words.
  List<PaperRecognition.Word> ordered=new ArrayList<>(words);
  ordered.sort(Comparator.comparingInt(w->w.order));
  Map<String,Row> rows=new LinkedHashMap<>();
  for(PaperRecognition.Word w:ordered){
   String key=w.sourceLine.isEmpty()?"word:"+w.id:w.sourceLine;
   if(w.sourceBlock.startsWith("heading:")||w.sourceBlock.startsWith("text:"))key=w.sourceBlock+"/"+key;
   rows.computeIfAbsent(key,k->new Row()).add(w);
  }
  return new ArrayList<>(rows.values());
 }
 private static List<Group> paragraphs(List<Row> lines){
  ArrayList<Group> out=new ArrayList<>();ArrayList<Row> current=new ArrayList<>();
  String previous="";
  for(Row line:lines){
   String key=line.sourceBlock();
   if(!current.isEmpty()&&!key.equals(previous)){
    out.add(paragraph(current));current.clear();
   }
   if(!key.isEmpty())current.add(line);
   previous=key;
  }
  if(!current.isEmpty())out.add(paragraph(current));return out;
 }
 private static Group paragraph(List<Row> lines){
  RectF rect=new RectF(lines.get(0).bounds);List<String> ids=new ArrayList<>();StringBuilder raw=new StringBuilder(),candidate=new StringBuilder();
  for(Row r:lines){
   Group line=r.line();rect.union(r.bounds);ids.addAll(line.wordIds);
   if(raw.length()>0){raw.append('\n');
    // Preserve original hyphen. A line-break-join candidate can be reviewed
    // by the user without silently deleting an actual lexical hyphen.
    if(candidate.length()>0&&candidate.charAt(candidate.length()-1)=='-'&&!line.text.isEmpty()&&Character.isLowerCase(line.text.charAt(0))){}
    else candidate.append(' ');
   }
   raw.append(line.text);candidate.append(line.text);
  }
  Group g=new Group("paragraph",lines.get(0).col,rect,ids,raw.toString(),candidate.toString());
  g.sourceBlock=lines.get(0).sourceBlock();return g;
 }
 static Analysis analyze(List<PaperRecognition.Word> words,Bitmap bitmap,int rotation){
  List<String> warnings=new ArrayList<>();List<Table> tables=new ArrayList<>();
  boolean tableRegion=false;
  if(bitmap!=null){
   try{tableRegion=PaperRegions.apply(PaperRegions.infer(bitmap,rotation),words);}
   catch(Exception|LinkageError|OutOfMemoryError e){warnings.add("版面模型不可用，保留引擎行："+e.getClass().getSimpleName());}
   try(PaperImage input=PaperImage.raw(bitmap);PaperVision cv=new PaperVision(input.bitmap)){
    tables=cv.grids(rotation,words,warnings);
   }catch(RuntimeException|LinkageError|OutOfMemoryError e){warnings.add("表格处理不可用，请核对原图");}
   if(tableRegion&&tables.isEmpty())warnings.add("模型检测到表格，未确认完整单元格，请查看原图");
  }
  List<Row> ordered=rows(words);
  ArrayList<Group> lines=new ArrayList<>();ArrayList<PaperRecognition.Word> reading=new ArrayList<>();
  for(Row row:ordered){lines.add(row.line());reading.addAll(row.words);}
  return new Analysis(reading,lines,paragraphs(ordered),tables,warnings);
 }
}
