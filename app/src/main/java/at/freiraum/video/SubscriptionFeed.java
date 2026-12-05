package at.freiraum.video;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntConsumer;
import org.json.JSONException;

final class SubscriptionFeed {
    static final int VIDEO_LIMIT=100, VIDEOS_PER_CHANNEL=10;
    static final int CHANNEL_BATCH=50;
    private static final int PARALLEL=6;

    interface Source {
        YouTubeAccountApi.Page subscriptions(String token,String page) throws IOException,JSONException;
        Map<String,String> feedUploadPlaylists(String token,List<String> channels) throws IOException,JSONException;
        List<Video> feedVideos(String token,String uploads,String channel) throws IOException,JSONException;
    }
    static final class Video {
        final String id,title,channel,thumbnail;
        final Instant published;
        Video(String id,String title,String channel,String thumbnail,Instant published) {
            this.id=id; this.title=title; this.channel=channel; this.thumbnail=thumbnail; this.published=published;
        }
    }
    static final class Result {
        final List<Video> videos;
        final int channels,unavailable;
        Result(List<Video> videos,int channels,int unavailable) {
            this.videos=Collections.unmodifiableList(new ArrayList<>(videos));
            this.channels=channels; this.unavailable=unavailable;
        }
    }

    private final Source source;
    SubscriptionFeed(Source source) { this.source=source; }

    Result load(String token,IntConsumer progress) throws IOException,JSONException,InterruptedException {
        Map<String,String> channels=new LinkedHashMap<>();
        Set<String> seenPages=new LinkedHashSet<>();
        String page="";
        do {
            if(Thread.currentThread().isInterrupted()) throw new InterruptedException();
            if(!seenPages.add(page)) throw new IOException("Wiederholte Seite beim Laden der Abos");
            YouTubeAccountApi.Page result=source.subscriptions(token,page);
            for(YouTubeAccountApi.Entry entry:result.entries) channels.putIfAbsent(entry.id,entry.title);
            page=result.next;
        } while(!page.isEmpty());
        if(channels.isEmpty()) return new Result(Collections.emptyList(),0,0);

        List<String> ids=new ArrayList<>(channels.keySet());
        Map<String,String> uploads=new LinkedHashMap<>();
        for(int i=0;i<ids.size();i+=CHANNEL_BATCH) {
            if(Thread.currentThread().isInterrupted()) throw new InterruptedException();
            uploads.putAll(source.feedUploadPlaylists(token,ids.subList(i,Math.min(i+CHANNEL_BATCH,ids.size()))));
        }
        List<Map.Entry<String,String>> tasks=new ArrayList<>();
        for(Map.Entry<String,String> item:uploads.entrySet()) {
            if(channels.containsKey(item.getKey())) tasks.add(item);
        }
        int unavailable=channels.size()-tasks.size();
        if(tasks.isEmpty()) return new Result(Collections.emptyList(),channels.size(),unavailable);

        ExecutorService threads=Executors.newFixedThreadPool(PARALLEL);
        ExecutorCompletionService<List<Video>> queue=new ExecutorCompletionService<>(threads);
        List<Future<List<Video>>> active=new ArrayList<>();
        List<Video> found=new ArrayList<>();
        Exception firstFailure=null;
        int submitted=0,successful=0;
        try {
            progress.accept(unavailable);
            while(submitted<Math.min(PARALLEL,tasks.size())) {
                active.add(submit(queue,token,tasks.get(submitted++),channels));
            }
            for(int completed=1;completed<=tasks.size();completed++) {
                Future<List<Video>> result=queue.take();
                active.remove(result);
                try { found.addAll(result.get()); successful++; }
                catch(ExecutionException error) {
                    Throwable cause=error.getCause();
                    if(cause instanceof YouTubeAccountApi.ApiError) {
                        YouTubeAccountApi.ApiError api=(YouTubeAccountApi.ApiError)cause;
                        if(api.code==401 || api.reason.equals("quotaExceeded")
                            || api.reason.equals("dailyLimitExceeded") || api.reason.equals("accessNotConfigured")) throw api;
                    }
                    if(!(cause instanceof IOException) && !(cause instanceof JSONException)) throw new IOException("Fehler beim Laden der Uploads",cause);
                    if(firstFailure==null) firstFailure=(Exception)cause;
                    unavailable++;
                }
                progress.accept(channels.size()-tasks.size()+completed);
                if(submitted<tasks.size()) active.add(submit(queue,token,tasks.get(submitted++),channels));
            }
        } finally {
            for(Future<List<Video>> future:active) future.cancel(true);
            threads.shutdownNow();
        }
        if(successful==0 && firstFailure instanceof IOException) throw (IOException)firstFailure;
        if(successful==0 && firstFailure instanceof JSONException) throw (JSONException)firstFailure;
        return new Result(newest(found),channels.size(),unavailable);
    }

    private Future<List<Video>> submit(ExecutorCompletionService<List<Video>> queue,String token,
        Map.Entry<String,String> task,Map<String,String> channels) {
        return queue.submit(()->source.feedVideos(token,task.getValue(),channels.get(task.getKey())));
    }

    static List<Video> newest(List<Video> videos) {
        List<Video> sorted=new ArrayList<>(videos);
        sorted.sort(Comparator.comparing((Video video)->video.published).reversed().thenComparing(video->video.id));
        Map<String,Video> distinct=new LinkedHashMap<>();
        for(Video video:sorted) {
            distinct.putIfAbsent(video.id,video);
            if(distinct.size()==VIDEO_LIMIT) break;
        }
        return new ArrayList<>(distinct.values());
    }
}
