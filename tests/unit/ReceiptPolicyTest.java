package studio.paper.workspace;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReceiptPolicyTest {
    @Test public void relayLimitIsInBytes(){
        assertFalse(ReceiptPolicy.oversized(1048576));
        assertTrue(ReceiptPolicy.oversized(1048577));
    }
    @Test public void transientErrorsMustKeepTheReceipt(){
        for(int status:new int[]{401,408,429,500,502,503,504})assertFalse(ReceiptPolicy.rejected(status));
        for(int status:new int[]{400,404,413})assertTrue(ReceiptPolicy.rejected(status));
    }
}
