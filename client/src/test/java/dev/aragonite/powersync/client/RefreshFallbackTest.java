package dev.aragonite.powersync.client;
import org.json.*;import org.junit.Test;import static org.junit.Assert.*;
public class RefreshFallbackTest {
 static JSONObject entry()throws Exception {return new JSONObject().put("a",new JSONObject().put("h","https://x").put("k","v")).put("n",1);}
 static JSONObject readBack(JSONObject e,String id,String cur)throws Exception {return new JSONObject().put("curClusterId",cur).put("clusterMap",new JSONObject().put(id,e));}
 @Test public void identicalIsKept()throws Exception {assertTrue(RefreshFallback.writtenEntryKept(entry(),readBack(entry(),"c1","c1"),"c1","c1"));}
 @Test public void differingHostValueIsNotKept()throws Exception {JSONObject e=entry();e.getJSONObject("a").put("h","https://y");assertFalse(RefreshFallback.writtenEntryKept(entry(),readBack(e,"c1","c1"),"c1","c1"));}
 @Test public void missingEntryIsNotKept()throws Exception {JSONObject r=new JSONObject().put("curClusterId","c1").put("clusterMap",new JSONObject());assertFalse(RefreshFallback.writtenEntryKept(entry(),r,"c1","c1"));}
 @Test public void extraKeyIsNotKept()throws Exception {JSONObject e=entry().put("extra",true);assertFalse(RefreshFallback.writtenEntryKept(entry(),readBack(e,"c1","c1"),"c1","c1"));}
 @Test public void changedSelectionIsNotKept()throws Exception {assertFalse(RefreshFallback.writtenEntryKept(entry(),readBack(entry(),"c1","other"),"c1","c1"));}
 @Test public void keyOrderIsIgnored()throws Exception {JSONObject e=new JSONObject().put("n",1).put("a",new JSONObject().put("k","v").put("h","https://x"));assertTrue(RefreshFallback.writtenEntryKept(entry(),readBack(e,"c1","c1"),"c1","c1"));}
}
