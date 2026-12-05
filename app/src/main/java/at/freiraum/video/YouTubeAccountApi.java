package at.freiraum.video;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Uses a separate client: bearer tokens are sent only to the official account API. */
final class YouTubeAccountApi implements SubscriptionFeed.Source {
    static final String SCOPE="https://www.googleapis.com/auth/youtube.readonly";
    private final OkHttpClient client;
    YouTubeAccountApi() {
        this(new OkHttpClient.Builder()
            .connectTimeout(20,java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30,java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(40,java.util.concurrent.TimeUnit.SECONDS).followRedirects(false).build());
    }
    YouTubeAccountApi(OkHttpClient client) { this.client=client; }
    static final class ApiError extends IOException {
        final int code; final String reason;
        ApiError(int code,String reason) { super("YouTube API HTTP "+code); this.code=code; this.reason=reason; }
    }
    static final class Entry {
        final String id,title,kind;
        Entry(String id,String title,String kind) { this.id=id; this.title=title; this.kind=kind; }
        @Override public String toString() { return title+"\n"+(kind.equals("channel")?"Kanal öffnen":kind.equals("playlist")?"Playlist öffnen":"Video abspielen"); }
    }
    static final class Page {
        final List<Entry> entries; final String next;
        Page(List<Entry> entries,String next) { this.entries=entries; this.next=next; }
    }
    private JSONObject get(String token,String resource,String... pairs) throws IOException,JSONException {
        if(token==null || token.isEmpty()) throw new ApiError(401,"authRequired");
        HttpUrl.Builder url=HttpUrl.get("https://www.googleapis.com/youtube/v3/"+resource).newBuilder();
        for(int i=0;i<pairs.length;i+=2) if(pairs[i+1]!=null && !pairs[i+1].isEmpty()) url.addQueryParameter(pairs[i],pairs[i+1]);
        Request request=new Request.Builder().url(url.build()).header("Authorization","Bearer "+token).build();
        try(Response response=client.newCall(request).execute()) {
            String body=response.body()==null?"{}":response.body().string();
            if(!response.isSuccessful()) {
                String reason="unknown";
                try { reason=new JSONObject(body).getJSONObject("error").getJSONArray("errors").getJSONObject(0).optString("reason","unknown"); }
                catch(JSONException ignored) { }
                throw new ApiError(response.code(),reason);
            }
            return new JSONObject(body);
        }
    }
    String channelName(String token) throws IOException,JSONException {
        JSONArray items=get(token,"channels","part","snippet","mine","true").optJSONArray("items");
        return items==null || items.length()==0?"YouTube-Konto":items.getJSONObject(0).getJSONObject("snippet").optString("title","YouTube-Konto");
    }
    @Override public Page subscriptions(String token,String page) throws IOException,JSONException {
        return parse(get(token,"subscriptions","part","snippet","mine","true","maxResults","50","pageToken",page,"order","alphabetical"),"channel");
    }
    Page playlists(String token,String page) throws IOException,JSONException {
        return parse(get(token,"playlists","part","snippet","mine","true","maxResults","50","pageToken",page),"playlist");
    }
    Page playlistVideos(String token,String id,String page) throws IOException,JSONException {
        return parse(get(token,"playlistItems","part","snippet,contentDetails","playlistId",id,"maxResults","50","pageToken",page),"video");
    }
    String uploads(String token,String channel) throws IOException,JSONException {
        JSONArray items=get(token,"channels","part","contentDetails","id",channel).optJSONArray("items");
        if(items==null || items.length()==0) throw new IOException("Kanal nicht verfügbar");
        return items.getJSONObject(0).getJSONObject("contentDetails").getJSONObject("relatedPlaylists").getString("uploads");
    }
    @Override public Map<String,String> feedUploadPlaylists(String token,List<String> channels) throws IOException,JSONException {
        if(channels.isEmpty()) return new LinkedHashMap<>();
        return parseFeedUploadPlaylists(get(token,"channels","part","contentDetails","id",String.join(",",channels),
            "maxResults",String.valueOf(SubscriptionFeed.CHANNEL_BATCH),
            "fields","items(id,contentDetails/relatedPlaylists/uploads)"));
    }
    static Map<String,String> parseFeedUploadPlaylists(JSONObject json) {
        Map<String,String> result=new LinkedHashMap<>();
        JSONArray items=json.optJSONArray("items");
        if(items!=null) for(int i=0;i<items.length();i++) {
            JSONObject item=items.optJSONObject(i);
            if(item==null) continue;
            JSONObject details=item.optJSONObject("contentDetails");
            JSONObject playlists=details==null?null:details.optJSONObject("relatedPlaylists");
            String id=item.optString("id","");
            String uploads=playlists==null?"":playlists.optString("uploads","");
            if(!id.isEmpty() && !uploads.isEmpty()) result.put(id,uploads);
        }
        return result;
    }
    @Override public List<SubscriptionFeed.Video> feedVideos(String token,String uploads,String channel) throws IOException,JSONException {
        return parseFeedVideos(get(token,"playlistItems","part","snippet,contentDetails,status","playlistId",uploads,
            "maxResults",String.valueOf(SubscriptionFeed.VIDEOS_PER_CHANNEL),
            "fields","items(contentDetails(videoId,videoPublishedAt),snippet(title,videoOwnerChannelTitle,thumbnails),status/privacyStatus)"),channel);
    }
    static List<SubscriptionFeed.Video> parseFeedVideos(JSONObject json,String channel) {
        List<SubscriptionFeed.Video> result=new ArrayList<>();
        JSONArray items=json.optJSONArray("items");
        if(items!=null) for(int i=0;i<items.length();i++) {
            JSONObject item=items.optJSONObject(i);
            if(item==null) continue;
            JSONObject status=item.optJSONObject("status");
            if(status!=null && !status.optString("privacyStatus","public").equals("public")) continue;
            JSONObject details=item.optJSONObject("contentDetails"),snippet=item.optJSONObject("snippet");
            if(details==null || snippet==null) continue;
            String id=details.optString("videoId","");
            String title=snippet.optString("title","");
            if(!id.matches("[A-Za-z0-9_-]{11}") || title.isEmpty() || title.equals("Deleted video") || title.equals("Private video")) continue;
            Instant published;
            try { published=Instant.parse(details.optString("videoPublishedAt","")); }
            catch(DateTimeParseException ignored) { continue; }
            if(published.isAfter(Instant.now())) continue;
            String owner=snippet.optString("videoOwnerChannelTitle","");
            result.add(new SubscriptionFeed.Video(id,title,owner.isEmpty()?channel:owner,thumbnail(snippet),published));
        }
        return result;
    }
    private static String thumbnail(JSONObject snippet) {
        JSONObject thumbnails=snippet.optJSONObject("thumbnails");
        if(thumbnails!=null) for(String quality:new String[]{"high","medium","default"}) {
            JSONObject candidate=thumbnails.optJSONObject(quality);
            String value=candidate==null?"":candidate.optString("url","");
            if(!value.isEmpty()) return value;
        }
        return "";
    }
    static Page parse(JSONObject json,String kind) throws JSONException {
        List<Entry> entries=new ArrayList<>(); JSONArray items=json.optJSONArray("items");
        if(items!=null) for(int i=0;i<items.length();i++) {
            JSONObject item=items.optJSONObject(i);
            if(item==null) continue;
            JSONObject snippet=item.optJSONObject("snippet"); if(snippet==null) continue;
            String id;
            if(kind.equals("channel")) { JSONObject resource=snippet.optJSONObject("resourceId"); id=resource==null?"":resource.optString("channelId",""); }
            else if(kind.equals("video")) { JSONObject detail=item.optJSONObject("contentDetails"); id=detail==null?"":detail.optString("videoId",""); }
            else id=item.optString("id","");
            String title=snippet.optString("title","");
            if(id.isEmpty() || title.isEmpty() || title.equals("Deleted video") || title.equals("Private video")) continue;
            entries.add(new Entry(id,title,kind));
        }
        return new Page(entries,json.optString("nextPageToken",""));
    }
    void revoke(String token) throws IOException {
        Request request=new Request.Builder().url("https://oauth2.googleapis.com/revoke")
            .post(new okhttp3.FormBody.Builder().add("token",token).build()).build();
        try(Response response=client.newCall(request).execute()) {
            if(!response.isSuccessful()) throw new IOException("Widerruf fehlgeschlagen");
        }
    }
}
