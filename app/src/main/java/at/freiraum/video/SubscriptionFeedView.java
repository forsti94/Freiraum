package at.freiraum.video;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

final class SubscriptionFeedView extends LinearLayout {
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("d. MMM yyyy",Locale.GERMAN);
    private final Activity activity;
    private final TextView message;
    private final Button refresh;
    private final ProgressBar progress;
    private final RecyclerView list;
    private final Cards cards;
    private final ExecutorService images=Executors.newFixedThreadPool(3);
    private final OkHttpClient thumbnails=new OkHttpClient.Builder().callTimeout(15,TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build();
    private final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(8*1024*1024) {
        @Override protected int sizeOf(String key,Bitmap image) { return image.getAllocationByteCount(); }
    };

    SubscriptionFeedView(Activity activity,Runnable goBack,Runnable reload,Consumer<String> open) {
        super(activity); this.activity=activity;
        setOrientation(VERTICAL); setBackgroundColor(Ui.BG); Ui.insets(this);
        LinearLayout content=new LinearLayout(activity); content.setOrientation(VERTICAL);
        content.setPadding(dp(16),dp(10),dp(16),0);
        addView(content,new LayoutParams(-1,-1));

        LinearLayout header=new LinearLayout(activity); header.setGravity(Gravity.CENTER_VERTICAL);
        Button back=Ui.button(activity,"‹",false); back.setContentDescription("Zurück zum YouTube-Konto");
        back.setOnClickListener(v->goBack.run()); header.addView(back,new LayoutParams(dp(48),dp(48)));
        TextView title=Ui.text(activity,"Abos",27,Ui.TEXT,true); title.setPadding(dp(12),0,0,0);
        header.addView(title,new LayoutParams(0,-2,1));
        refresh=Ui.button(activity,"Aktualisieren",false); refresh.setOnClickListener(v->reload.run());
        header.addView(refresh,new LayoutParams(-2,dp(48))); content.addView(header);

        message=Ui.text(activity,"Neueste Videos deiner Abos",14,Ui.MUTED,false);
        message.setPadding(0,dp(13),0,dp(13)); content.addView(message);
        progress=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true); progress.setVisibility(GONE); content.addView(progress,new LayoutParams(-1,dp(4)));

        list=new RecyclerView(activity); list.setLayoutManager(new LinearLayoutManager(activity));
        list.setClipToPadding(false); list.setPadding(0,0,0,dp(16));
        cards=new Cards(open); list.setAdapter(cards);
        content.addView(list,new LayoutParams(-1,0,1));
    }
    private int dp(float value) { return Ui.dp(activity,value); }
    void loading(boolean busy) {
        refresh.setEnabled(!busy); progress.setVisibility(busy?VISIBLE:GONE);
    }
    void message(String value) { message.setText(value); }
    void show(List<SubscriptionFeed.Video> videos) {
        cards.entries.clear(); cards.entries.addAll(videos); cards.notifyDataSetChanged();
        list.scrollToPosition(0);
    }
    void destroy() { images.shutdownNow(); thumbnails.dispatcher().cancelAll(); cache.evictAll(); }

    private final class Cards extends RecyclerView.Adapter<Card> {
        final List<SubscriptionFeed.Video> entries=new ArrayList<>();
        private final Consumer<String> open;
        Cards(Consumer<String> open) { this.open=open; }
        @Override public int getItemCount() { return entries.size(); }
        @Override public Card onCreateViewHolder(ViewGroup parent,int type) {
            LinearLayout card=new LinearLayout(activity); card.setOrientation(VERTICAL);
            card.setBackground(Ui.background(Ui.SURFACE,dp(14))); card.setClipToOutline(true);
            RecyclerView.LayoutParams params=new RecyclerView.LayoutParams(-1,-2); params.bottomMargin=dp(16); card.setLayoutParams(params);
            ImageView image=new ImageView(activity); image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            image.setBackgroundColor(Ui.SURFACE);
            int width=parent.getWidth()>0?parent.getWidth():getResources().getDisplayMetrics().widthPixels-dp(32);
            card.addView(image,new LayoutParams(-1,Math.min(dp(280),Math.max(dp(100),width*9/16))));
            TextView title=Ui.text(activity,"",17,Ui.TEXT,true); title.setMaxLines(2); title.setEllipsize(TextUtils.TruncateAt.END);
            title.setPadding(dp(12),dp(11),dp(12),dp(4)); card.addView(title);
            TextView detail=Ui.text(activity,"",13,Ui.MUTED,false); detail.setMaxLines(2);
            detail.setEllipsize(TextUtils.TruncateAt.END); detail.setPadding(dp(12),0,dp(12),dp(12)); card.addView(detail);
            return new Card(card,image,title,detail);
        }
        @Override public void onBindViewHolder(Card card,int position) {
            SubscriptionFeed.Video video=entries.get(position);
            card.title.setText(video.title);
            card.detail.setText(video.channel+" · "+DATE.format(video.published.atZone(ZoneId.systemDefault())));
            card.itemView.setOnClickListener(v->open.accept(video.id));
            if(card.download!=null) card.download.cancel(true);
            card.image.setTag(video); card.image.setImageDrawable(null);
            HttpUrl url=HttpUrl.parse(video.thumbnail);
            if(url==null || !url.isHttps() || !(url.host().equals("ytimg.com") || url.host().endsWith(".ytimg.com"))) return;
            Bitmap saved=cache.get(video.thumbnail);
            if(saved!=null) { card.image.setImageBitmap(saved); return; }
            if(images.isShutdown()) return;
            card.download=images.submit(()-> {
                if(Thread.currentThread().isInterrupted()) return;
                try(Response response=thumbnails.newCall(new Request.Builder().url(url).build()).execute()) {
                    if(!response.isSuccessful() || response.body()==null) return;
                    Bitmap bitmap=BitmapFactory.decodeStream(response.body().byteStream());
                    if(bitmap==null || Thread.currentThread().isInterrupted()) return;
                    cache.put(video.thumbnail,bitmap);
                    activity.runOnUiThread(()-> { if(!activity.isDestroyed() && card.image.getTag()==video) card.image.setImageBitmap(bitmap); });
                } catch(java.io.IOException ignored) { /* Playable even if a thumbnail cannot load. */ }
            });
        }
        @Override public void onViewRecycled(Card card) {
            if(card.download!=null) card.download.cancel(true);
            card.download=null; card.image.setTag(null); card.image.setImageDrawable(null);
        }
    }

    private static final class Card extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView title,detail;
        Future<?> download;
        Card(View view,ImageView image,TextView title,TextView detail) {
            super(view); this.image=image; this.title=title; this.detail=detail;
        }
    }
}
