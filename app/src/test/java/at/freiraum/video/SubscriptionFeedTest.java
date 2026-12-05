package at.freiraum.video;

import static org.junit.Assert.*;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;
import org.junit.Test;

public class SubscriptionFeedTest {
    private static SubscriptionFeed.Video video(String id,long time) {
        return new SubscriptionFeed.Video(id,id,"Kanal","",Instant.ofEpochSecond(time));
    }

    @Test public void showsNewestFirstAndDeduplicatesAcrossChannels() {
        List<SubscriptionFeed.Video> result=SubscriptionFeed.newest(List.of(
            video("a",1),video("b",3),video("a",5),video("c",3)));
        assertEquals(3,result.size());
        assertEquals("a",result.get(0).id);
        assertEquals(5,result.get(0).published.getEpochSecond());
        assertEquals("b",result.get(1).id);
        assertEquals("c",result.get(2).id);
    }

    @Test public void capsFeedAtLatestHundred() {
        List<SubscriptionFeed.Video> source=new ArrayList<>();
        for(int i=0;i<120;i++) source.add(video("id"+i,i));
        List<SubscriptionFeed.Video> result=SubscriptionFeed.newest(source);
        assertEquals(100,result.size());
        assertEquals("id119",result.get(0).id);
        assertEquals("id20",result.get(99).id);
    }

    @Test public void usesAllSubscriptionPagesAndKeepsPartialResults() throws Exception {
        List<Integer> channelBatches=new ArrayList<>();
        AtomicInteger inFlight=new AtomicInteger(),peak=new AtomicInteger();
        SubscriptionFeed.Source fake=new SubscriptionFeed.Source() {
            @Override public YouTubeAccountApi.Page subscriptions(String token,String page) {
                List<YouTubeAccountApi.Entry> entries=new ArrayList<>();
                if(page.isEmpty()) {
                    for(int i=0;i<50;i++) entries.add(new YouTubeAccountApi.Entry("c"+i,"Channel "+i,"channel"));
                    return new YouTubeAccountApi.Page(entries,"next");
                }
                entries.add(new YouTubeAccountApi.Entry("c0","Already seen","channel"));
                entries.add(new YouTubeAccountApi.Entry("c50","Last","channel"));
                entries.add(new YouTubeAccountApi.Entry("missing","Missing","channel"));
                return new YouTubeAccountApi.Page(entries,"");
            }
            @Override public Map<String,String> feedUploadPlaylists(String token,List<String> channels) {
                channelBatches.add(channels.size());
                Map<String,String> uploads=new LinkedHashMap<>();
                for(String channel:channels) if(!channel.equals("missing")) uploads.put(channel,channel.substring(1));
                return uploads;
            }
            @Override public List<SubscriptionFeed.Video> feedVideos(String token,String uploads,String channel) throws IOException {
                peak.accumulateAndGet(inFlight.incrementAndGet(),Math::max);
                try {
                    if(uploads.equals("6")) throw new IOException("A channel failed");
                    return List.of(video(uploads,Integer.parseInt(uploads)));
                } finally { inFlight.decrementAndGet(); }
            }
        };
        AtomicInteger progress=new AtomicInteger();
        SubscriptionFeed.Result result=new SubscriptionFeed(fake).load("token",progress::set);
        assertEquals(List.of(50,2),channelBatches);
        assertEquals(52,result.channels);
        assertEquals(2,result.unavailable);
        assertEquals(50,result.videos.size());
        assertEquals("50",result.videos.get(0).id);
        assertEquals(52,progress.get());
        assertTrue(peak.get()<=6);
    }

    @Test public void tokenErrorsAbortFeedRatherThanHidingThem() throws Exception {
        SubscriptionFeed.Source fake=new SubscriptionFeed.Source() {
            @Override public YouTubeAccountApi.Page subscriptions(String token,String page) {
                return new YouTubeAccountApi.Page(List.of(new YouTubeAccountApi.Entry("c0","Channel","channel")),"");
            }
            @Override public Map<String,String> feedUploadPlaylists(String token,List<String> channels) {
                return Collections.singletonMap("c0","uploads");
            }
            @Override public List<SubscriptionFeed.Video> feedVideos(String token,String uploads,String channel) throws IOException {
                throw new YouTubeAccountApi.ApiError(401,"authError");
            }
        };
        try {
            new SubscriptionFeed(fake).load("expired",ignored->{});
            fail("Auth error should not be swallowed");
        } catch(YouTubeAccountApi.ApiError error) { assertEquals(401,error.code); }
    }

    @Test public void parsesYouTubeUploadDateOwnerAndThumbnail() throws Exception {
        JSONObject item=new JSONObject("{\"contentDetails\":{\"videoId\":\"abcdefghijk\",\"videoPublishedAt\":\"2025-01-02T03:04:05Z\"},"
            +"\"snippet\":{\"title\":\"Upload\",\"publishedAt\":\"2025-06-07T08:09:10Z\",\"videoOwnerChannelTitle\":\"Creator\","
            +"\"thumbnails\":{\"default\":{\"url\":\"https://i.ytimg.com/low.jpg\"},\"high\":{\"url\":\"https://i.ytimg.com/high.jpg\"}}},"
            +"\"status\":{\"privacyStatus\":\"public\"}}");
        JSONObject hidden=new JSONObject(item.toString());
        hidden.getJSONObject("status").put("privacyStatus","private");
        JSONObject placeholder=new JSONObject(item.toString());
        placeholder.getJSONObject("snippet").put("title","Deleted video");
        List<SubscriptionFeed.Video> result=YouTubeAccountApi.parseFeedVideos(new JSONObject()
            .put("items",new org.json.JSONArray(List.of(item,hidden,placeholder))),"Fallback");
        assertEquals(1,result.size());
        SubscriptionFeed.Video upload=result.get(0);
        assertEquals("abcdefghijk",upload.id);
        assertEquals("Creator",upload.channel);
        assertEquals("https://i.ytimg.com/high.jpg",upload.thumbnail);
        assertEquals(Instant.parse("2025-01-02T03:04:05Z"),upload.published);
    }
}
