package studio.paper.workspace;

import org.junit.Test;
import static org.junit.Assert.*;

public class SourceBlockTest {
 @Test public void contiguousLinesShareBlockOnlyWithinPage(){
  assertTrue(TextStructure.continues(0,"pdf:1",0,"pdf:1"));
  assertFalse(TextStructure.continues(1,"pdf:1",0,"pdf:1"));
  assertFalse(TextStructure.continues(0,"pdf:2",0,"pdf:1"));
 }
 @Test public void missingOrMixedSourcesBreakContinuity(){
  assertFalse(TextStructure.continues(0,"",0,""));
  assertFalse(TextStructure.continues(0,"pdf:1",0,""));
  assertFalse(TextStructure.continues(0,"mlkit-chinese:0:1",0,"mlkit-latin:0:1"));
 }
}
