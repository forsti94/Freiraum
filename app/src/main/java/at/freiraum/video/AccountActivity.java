package at.freiraum.video;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.ClearTokenRequest;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.Scope;
import java.util.Collections;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class AccountActivity extends Activity {
    private static final int AUTH=501;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final YouTubeAccountApi api=new YouTubeAccountApi();
    private final SubscriptionFeed feed=new SubscriptionFeed(api);
    private final ExecutorService feedWorker=Executors.newSingleThreadExecutor();
    private static final long FEED_CACHE_MS=5*60*1000L;
    private LinearLayout accountView;
    private SubscriptionFeedView feedView;
    private Future<?> feedTask;
    private SubscriptionFeed.Result feedCache;
    private String feedDisplayedToken;
    private long feedLoadedAt;
    private boolean feedVisible;
    private ArrayAdapter<YouTubeAccountApi.Entry> adapter;
    private TextView status;
    private Button connect,subscriptions,playlists,disconnect,more,feedButton;
    private ProgressBar progress;
    private SharedPreferences preferences;
    private String pending="profile",mode="subscriptions",playlistId="",nextPage="";
    private boolean busy,waitingForAuthorization;
    private int generation;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state); preferences=getSharedPreferences("youtube-account",MODE_PRIVATE);
        if(state!=null) { pending=state.getString("pending","profile"); mode=state.getString("mode","subscriptions"); playlistId=state.getString("playlistId",""); }
        LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(Ui.BG);
        accountView=root;
        FrameLayout screen=new FrameLayout(this);
        screen.addView(accountView,new FrameLayout.LayoutParams(-1,-1));
        feedView=new SubscriptionFeedView(this,this::hideFeed,()->authorize("refreshFeed"),this::openVideo);
        feedView.setVisibility(View.GONE);
        screen.addView(feedView,new FrameLayout.LayoutParams(-1,-1));
        setContentView(screen); Ui.insets(root);
        LinearLayout content=new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); content.setPadding(dp(20),dp(16),dp(20),dp(16)); root.addView(content,new LinearLayout.LayoutParams(-1,-1));
        Button back=Ui.button(this,"‹  Zurück zur Suche",false); back.setOnClickListener(v->finish()); content.addView(back);
        TextView heading=Ui.text(this,"Dein YouTube-Konto",26,Ui.TEXT,true); heading.setPadding(0,dp(26),0,dp(14)); content.addView(heading);
        TextView explanation=Ui.text(this,"Abos und eigene Playlists an einem Ort. Google fragt dich nach Lesezugriff. Freiraum erhält kein Passwort und verändert dein Konto nicht.",14,Ui.MUTED,false);
        explanation.setLineSpacing(dp(4),1); content.addView(explanation);
        status=Ui.text(this,preferences.getBoolean("linked",false)?"Zuletzt verknüpft: "+preferences.getString("name","YouTube-Konto")+". Zum Laden Zugriff bestätigen.":"Noch kein Konto verknüpft.",14,Ui.TEXT,false);
        status.setPadding(0,dp(20),0,dp(12)); content.addView(status);
        connect=Ui.button(this,"Mit Google verknüpfen",true); connect.setOnClickListener(v->authorize("profile")); content.addView(connect);
        feedButton=Ui.button(this,"Neueste Videos aus deinen Abos",false);
        feedButton.setOnClickListener(v->showFeed());
        LinearLayout.LayoutParams feedParams=new LinearLayout.LayoutParams(-1,dp(48)); feedParams.topMargin=dp(8);
        content.addView(feedButton,feedParams);
        LinearLayout tabs=new LinearLayout(this); tabs.setPadding(0,dp(8),0,dp(14));
        subscriptions=Ui.button(this,"Meine Abos",false); subscriptions.setOnClickListener(v->{ mode="subscriptions"; authorize("load"); });
        playlists=Ui.button(this,"Meine Playlists",false); playlists.setOnClickListener(v->{ mode="playlists"; authorize("load"); });
        tabs.addView(subscriptions,new LinearLayout.LayoutParams(0,dp(48),1));
        LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(0,dp(48),1); pp.leftMargin=dp(8); tabs.addView(playlists,pp); content.addView(tabs);
        progress=new ProgressBar(this); progress.setVisibility(View.GONE); content.addView(progress,new LinearLayout.LayoutParams(dp(28),dp(28)));
        ListView list=new ListView(this); list.setDividerHeight(dp(10)); list.setCacheColorHint(Ui.BG);
        adapter=new ArrayAdapter<YouTubeAccountApi.Entry>(this,android.R.layout.simple_list_item_1){
            @Override public View getView(int position,View convert,android.view.ViewGroup parent) {
                TextView view=(TextView)super.getView(position,convert,parent); view.setTextColor(Ui.TEXT); view.setTextSize(15);
                view.setPadding(dp(14),dp(16),dp(14),dp(16)); view.setBackground(Ui.background(Ui.SURFACE,dp(12))); return view;
            }
        };
        list.setAdapter(adapter); list.setOnItemClickListener((parent,view,position,id)->open(adapter.getItem(position)));
        content.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        more=Ui.button(this,"Weitere laden",false); more.setVisibility(View.GONE); more.setOnClickListener(v->authorize("more")); content.addView(more);
        disconnect=Ui.button(this,"Kontoverknüpfung trennen",false); disconnect.setOnClickListener(v->new AlertDialog.Builder(this)
            .setTitle("Verknüpfung trennen?").setMessage("Der Google-Zugriff wird widerrufen und die lokalen Kontoinformationen werden entfernt.")
            .setPositiveButton("Trennen",(d,w)->authorize("disconnect")).setNegativeButton("Abbrechen",null).show());
        LinearLayout.LayoutParams dp=new LinearLayout.LayoutParams(-1,dp(48)); dp.topMargin=dp(12); content.addView(disconnect,dp);
        updateButtons();
        if(state!=null && state.getBoolean("feedVisible",false)) showFeed();
        else if(AccountSession.token()!=null) { status.setText("Verknüpft: "+preferences.getString("name","YouTube-Konto")); load(false); }
    }
    private int dp(float value) { return Ui.dp(this,value); }
    private void updateButtons() {
        connect.setEnabled(!busy); subscriptions.setEnabled(!busy); playlists.setEnabled(!busy); feedButton.setEnabled(!busy);
        feedView.loading(busy && feedVisible);
        disconnect.setEnabled(!busy); disconnect.setVisibility(preferences.getBoolean("linked",false)?View.VISIBLE:View.GONE);
        more.setEnabled(!busy); more.setVisibility(!busy && !nextPage.isEmpty()?View.VISIBLE:View.GONE);
        progress.setVisibility(busy?View.VISIBLE:View.GONE);
    }
    private void setBusy(boolean value) { busy=value; updateButtons(); }
    private void showStatus(String message) { if(feedVisible) feedView.message(message); else status.setText(message); }
    private void showFeed() {
        feedVisible=true; accountView.setVisibility(View.GONE); feedView.setVisibility(View.VISIBLE);
        if(!Objects.equals(AccountSession.token(),feedDisplayedToken)) clearFeed();
        authorize("feed");
    }
    private void hideFeed() {
        if(!feedVisible) return;
        ++generation;
        if(feedTask!=null) feedTask.cancel(true);
        waitingForAuthorization=false;
        pending="profile";
        feedVisible=false; accountView.setVisibility(View.VISIBLE); feedView.setVisibility(View.GONE);
        feedView.loading(false); setBusy(false);
    }
    @Override public void onBackPressed() {
        if(feedVisible) hideFeed(); else super.onBackPressed();
    }
    private void loadFeed(boolean refresh) {
        String access=AccountSession.token();
        if(access==null) { showStatus("Bitte bestätige den Google-Zugriff erneut."); return; }
        if(!access.equals(feedDisplayedToken)) clearFeed();
        if(feedCache!=null && !refresh && SystemClock.elapsedRealtime()-feedLoadedAt<FEED_CACHE_MS) {
            displayFeed(feedCache); return;
        }
        // Keep a previous successful result visible during a manual refresh.
        setBusy(true); showStatus("Neueste Videos werden geladen …");
        int task=++generation;
        feedTask=feedWorker.submit(()-> {
            try {
                SubscriptionFeed.Result result=feed.load(access,completed-> {
                    if(completed%10==0) runOnUiThread(()-> {
                        if(!isDestroyed() && task==generation) showStatus(completed==0?
                            "Neueste Videos werden geladen …":completed+" Kanäle geprüft …");
                    });
                });
                runOnUiThread(()-> {
                    if(isDestroyed() || task!=generation) return;
                    feedDisplayedToken=access;
                    if(result.unavailable==0) {
                        feedCache=result; feedLoadedAt=SystemClock.elapsedRealtime();
                    } else { feedCache=null; }
                    displayFeed(result);
                });
            } catch(InterruptedException ignored) { Thread.currentThread().interrupt(); }
            catch(Exception error) { fail(error,task); }
        });
    }
    private void displayFeed(SubscriptionFeed.Result result) {
        setBusy(false); feedView.show(result.videos);
        if(result.channels==0) showStatus("Du hast noch keine YouTube-Abos.");
        else if(result.unavailable==result.channels) showStatus("Die Uploads deiner Abos sind gerade nicht erreichbar.");
        else if(result.videos.isEmpty()) showStatus(result.unavailable==0?"Keine öffentlichen Videos in deinen Abos gefunden.":
            "Keine Videos gefunden. "+result.unavailable+" Kanäle konnten nicht geladen werden.");
        else showStatus(result.videos.size()+" neueste Videos · "+result.channels+" Abos"+
            (result.unavailable==0?"":" · "+result.unavailable+" nicht geladen"));
    }
    private void clearFeed() {
        feedCache=null; feedDisplayedToken=null; feedLoadedAt=0; feedView.show(Collections.emptyList());
    }
    private void openVideo(String id) { startActivity(new Intent(this,PlayerActivity.class).putExtra("url","https://www.youtube.com/watch?v="+id)); }
    private void authorize(String action) {
        if(busy) return; pending=action;
        if(AccountSession.token()!=null) { dispatch(); return; }
        if(GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(this)!=ConnectionResult.SUCCESS) {
            showStatus("Für die Google-Anmeldung sind aktuelle Google Play-Dienste erforderlich. Die normale Suche funktioniert weiterhin."); return;
        }
        setBusy(true); waitingForAuthorization=true; showStatus("Google-Zugriff wird geprüft …");
        AuthorizationRequest request=AuthorizationRequest.builder()
            .setRequestedScopes(Collections.singletonList(new Scope(YouTubeAccountApi.SCOPE))).build();
        int attempt=++generation;
        Identity.getAuthorizationClient(this).authorize(request)
            .addOnSuccessListener(this,result->{ if(!isDestroyed() && attempt==generation) authorized(result); })
            .addOnFailureListener(this,error->{ if(!isDestroyed() && attempt==generation) authError(error); });
    }
    private void authorized(AuthorizationResult result) {
        waitingForAuthorization=false;
        if(result.hasResolution()) {
            try {
                if(result.getPendingIntent()==null) throw new IllegalStateException();
                startIntentSenderForResult(result.getPendingIntent().getIntentSender(),AUTH,null,0,0,0);
            } catch(Exception error) { authError(error); }
            return;
        }
        if(result.getAccessToken()==null || !result.getGrantedScopes().contains(YouTubeAccountApi.SCOPE)) {
            setBusy(false); showStatus("Der YouTube-Lesezugriff wurde nicht freigegeben."); return;
        }
        AccountSession.set(result.getAccessToken()); preferences.edit().putBoolean("linked",true).apply();
        setBusy(false); dispatch();
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=AUTH) return;
        waitingForAuthorization=false;
        if(data==null) {
            setBusy(false);
            showStatus("Google hat kein Anmeldeergebnis zurückgegeben (Android-Ergebnis "+result+"). Prüfe zuerst die Google-Cloud-Einrichtung für Freiraum. Ein Abbruch oder eine fehlgeschlagene Freigabe ist ebenfalls möglich.");
            return;
        }
        // A non-OK Activity result can still contain Google's actual error status.
        // Parse it before deciding whether the authorization was cancelled.
        try { authorized(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data)); }
        catch(ApiException error) { authError(error); }
    }
    private void authError(Exception error) {
        waitingForAuthorization=false;
        setBusy(false);
        int code=error instanceof ApiException?((ApiException)error).getStatusCode():-1;
        if(code==10) {
            showStatus("Google-Fehler 10: Die App-Registrierung passt nicht zu dieser APK oder fehlt. Registriere "+getPackageName()+" mit dem SHA-1 aus der Einrichtungsanleitung in Google Cloud.");
        } else if(code==16 || code==12501) {
            showStatus("Google hat die Kontofreigabe nicht abgeschlossen (Code "+code+"). Das kann ein Abbruch oder eine fehlgeschlagene Freigabe sein. Falls bisher nur die APK installiert wurde, fehlt noch die Google-Cloud-Einrichtung.");
        } else {
            showStatus("Google-Anmeldung fehlgeschlagen (Code "+code+"). Prüfe Internetzugang, Google-Freigabe und App-Einrichtung.");
        }
    }
    private void dispatch() {
        if(pending.equals("disconnect")) { disconnect(); return; }
        if(pending.equals("feed") || pending.equals("refreshFeed")) { loadFeed(pending.equals("refreshFeed")); return; }
        if(pending.equals("profile")) { profile(); return; }
        load(pending.equals("more"));
    }
    private void profile() {
        setBusy(true); int token=++generation; String access=AccountSession.token();
        worker.execute(()-> {
            try {
                String name=api.channelName(access);
                runOnUiThread(()-> { if(isDestroyed() || token!=generation) return;
                    preferences.edit().putString("name",name).putBoolean("linked",true).apply();
                    setBusy(false); status.setText("Verknüpft: "+name); mode="subscriptions"; load(false);
                });
            } catch(Exception error) { fail(error,token); }
        });
    }
    private void load(boolean append) {
        if(busy) return;
        setBusy(true); int token=++generation; String access=AccountSession.token(),currentMode=mode,id=playlistId,page=append?nextPage:"";
        if(!append) { adapter.clear(); nextPage=""; }
        status.setText(currentMode.equals("subscriptions")?"Abos werden geladen …":currentMode.equals("playlists")?"Playlists werden geladen …":"Videos werden geladen …");
        worker.execute(()-> {
            try {
                YouTubeAccountApi.Page result=currentMode.equals("subscriptions")?api.subscriptions(access,page):
                    currentMode.equals("playlists")?api.playlists(access,page):api.playlistVideos(access,id,page);
                runOnUiThread(()-> { if(isDestroyed() || token!=generation) return;
                    adapter.addAll(result.entries); nextPage=result.next; setBusy(false);
                    status.setText(adapter.isEmpty()?"Keine Einträge vorhanden oder abrufbar.":adapter.getCount()+" Einträge · "+preferences.getString("name","YouTube-Konto"));
                });
            } catch(Exception error) { fail(error,token); }
        });
    }
    private void open(YouTubeAccountApi.Entry entry) {
        if(entry==null || busy) return;
        if(entry.kind.equals("video")) {
            openVideo(entry.id); return;
        }
        if(entry.kind.equals("playlist")) { playlistId=entry.id; mode="videos"; authorize("load"); return; }
        if(AccountSession.token()==null) { status.setText("Bitte den Google-Zugriff erneut bestätigen und den Kanal noch einmal wählen."); authorize("profile"); return; }
        setBusy(true); int token=++generation; String access=AccountSession.token();
        worker.execute(()-> {
            try {
                String uploads=api.uploads(access,entry.id);
                runOnUiThread(()-> { if(isDestroyed() || token!=generation) return; setBusy(false); playlistId=uploads; mode="videos"; load(false); });
            } catch(Exception error) { fail(error,token); }
        });
    }
    private void disconnect() {
        setBusy(true); int token=++generation; String access=AccountSession.token();
        worker.execute(()-> {
            try {
                api.revoke(access);
                runOnUiThread(()-> { if(isDestroyed() || token!=generation) return;
                    Identity.getAuthorizationClient(this).clearToken(ClearTokenRequest.builder().setToken(access).build());
                    AccountSession.clear(); preferences.edit().clear().apply(); adapter.clear(); nextPage=""; clearFeed();
                    setBusy(false); status.setText("Kontoverknüpfung getrennt und Google-Zugriff widerrufen.");
                });
            } catch(Exception error) { fail(error,token); }
        });
    }
    private void fail(Exception error,int token) {
        runOnUiThread(()-> { if(isDestroyed() || token!=generation) return; setBusy(false);
            if(error instanceof YouTubeAccountApi.ApiError) {
                YouTubeAccountApi.ApiError apiError=(YouTubeAccountApi.ApiError)error;
                if(apiError.code==401) {
                    String expired=AccountSession.token();
                    if(expired!=null) Identity.getAuthorizationClient(this).clearToken(ClearTokenRequest.builder().setToken(expired).build());
                    AccountSession.clear(); clearFeed(); showStatus("Die Google-Freigabe ist abgelaufen. Bitte erneut verknüpfen."); return;
                }
                if(apiError.reason.equals("accessNotConfigured") || apiError.reason.equals("forbidden")) { showStatus("YouTube-Kontozugriff nicht freigeschaltet. Prüfe YouTube Data API, OAuth-Einrichtung und Testnutzer in deinem Cloud-Projekt."); return; }
                if((apiError.reason.equals("quotaExceeded") || apiError.reason.equals("dailyLimitExceeded"))) { showStatus("Das YouTube-API-Kontingent ist aufgebraucht. Bitte später erneut versuchen."); return; }
            }
            if(feedVisible) { showStatus("Der Abo-Feed konnte nicht geladen werden. Prüfe deine Verbindung und tippe auf Aktualisieren."); return; }
            showStatus("Kontodaten konnten nicht geladen oder die Verknüpfung nicht getrennt werden. Prüfe die Verbindung und versuche es erneut.");
        });
    }
    @Override protected void onSaveInstanceState(Bundle out) { out.putString("pending",pending); out.putString("mode",mode); out.putString("playlistId",playlistId); out.putBoolean("feedVisible",feedVisible); super.onSaveInstanceState(out); }
    @Override protected void onStop() {
        if(waitingForAuthorization) {
            waitingForAuthorization=false; setBusy(false);
            showStatus("Google-Anmeldung unterbrochen. Bitte bei Bedarf erneut verknüpfen.");
        }
        super.onStop();
    }
    @Override protected void onDestroy() { generation++; worker.shutdownNow(); feedWorker.shutdownNow(); feedView.destroy(); super.onDestroy(); }
}
