package dev.aragonite.powersync.client;
import org.json.JSONException;
import org.json.JSONObject;

/** Decides whether a failed ksync refresh can be tolerated because the written cluster entry stuck. */
final class RefreshFallback {
 static final String NOTE = "refresh unavailable, using written entry";
 private RefreshFallback(){}
 static boolean writtenEntryKept(JSONObject written,JSONObject readBack,String id,String selected)throws JSONException {
  JSONObject map=readBack.optJSONObject("clusterMap");if(map==null)return false;
  JSONObject entry=map.optJSONObject(id);if(entry==null)return false;
  return NativeConfig.canonical(written).equals(NativeConfig.canonical(entry))&&selected!=null&&selected.equals(readBack.optString("curClusterId",null));
 }
}
