package at.freiraum.video;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class YouTubeAccountApiTest {
    @Test public void feedRequestsAndReadsAllChannelsInABatch() throws Exception {
        List<String> channels=new ArrayList<>();
        JSONArray items=new JSONArray();
        for(int i=0;i<50;i++) {
            String id="UC"+i;
            channels.add(id);
            items.put(new JSONObject().put("id",id).put("contentDetails",new JSONObject()
                .put("relatedPlaylists",new JSONObject().put("uploads","UU"+i))));
        }
        String payload=new JSONObject().put("items",items).toString();
        OkHttpClient client=new OkHttpClient.Builder().addInterceptor(chain->{
            assertEquals("www.googleapis.com",chain.request().url().host());
            assertEquals("/youtube/v3/channels",chain.request().url().encodedPath());
            assertEquals(String.join(",",channels),chain.request().url().queryParameter("id"));
            assertEquals("50",chain.request().url().queryParameter("maxResults"));
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(ResponseBody.create(payload,null)).build();
        }).build();

        Map<String,String> uploads=new YouTubeAccountApi(client).feedUploadPlaylists("test-token",channels);
        assertEquals(50,uploads.size());
        assertEquals("UU49",uploads.get("UC49"));
    }
    @Test public void subscriptionsUseChannelIdRatherThanSubscriptionId() throws Exception {
        YouTubeAccountApi.Page page=YouTubeAccountApi.parse(new JSONObject("{\"nextPageToken\":\"next\",\"items\":[{\"id\":\"subscription-id\",\"snippet\":{\"title\":\"Kanal\",\"resourceId\":{\"channelId\":\"channel-id\"}}}]}"),"channel");
        assertEquals("channel-id",page.entries.get(0).id);
        assertEquals("next",page.next);
    }
    @Test public void playlistSkipsUnavailableVideosAndKeepsPlayableIds() throws Exception {
        YouTubeAccountApi.Page page=YouTubeAccountApi.parse(new JSONObject("{\"items\":[{\"snippet\":{\"title\":\"Private video\"},\"contentDetails\":{\"videoId\":\"private\"}},{\"snippet\":{\"title\":\"Hallo\"},\"contentDetails\":{\"videoId\":\"jNQXAC9IVRw\"}},{\"id\":\"broken\"}]}"),"video");
        assertEquals(1,page.entries.size());
        assertEquals("jNQXAC9IVRw",page.entries.get(0).id);
        assertEquals("video",page.entries.get(0).kind);
        assertEquals("",page.next);
    }
    @Test public void emptyAccountIsAnEmptyPage() throws Exception {
        assertTrue(YouTubeAccountApi.parse(new JSONObject("{}"),"playlist").entries.isEmpty());
    }
}
