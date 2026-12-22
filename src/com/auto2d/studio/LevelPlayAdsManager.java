package com.auto2d.studio;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.gms.ads.identifier.AdvertisingIdClient;
import com.unity3d.mediation.LevelPlay;
import com.unity3d.mediation.LevelPlayAdError;
import com.unity3d.mediation.LevelPlayAdInfo;
import com.unity3d.mediation.LevelPlayAdSize;
import com.unity3d.mediation.LevelPlayConfiguration;
import com.unity3d.mediation.LevelPlayInitError;
import com.unity3d.mediation.LevelPlayInitListener;
import com.unity3d.mediation.LevelPlayInitRequest;
import com.unity3d.mediation.banner.LevelPlayBannerAdView;
import com.unity3d.mediation.banner.LevelPlayBannerAdViewListener;
import com.unity3d.mediation.interstitial.LevelPlayInterstitialAd;
import com.unity3d.mediation.interstitial.LevelPlayInterstitialAdListener;
import com.unity3d.mediation.rewarded.LevelPlayReward;
import com.unity3d.mediation.rewarded.LevelPlayRewardedAd;
import com.unity3d.mediation.rewarded.LevelPlayRewardedAdListener;
import org.json.JSONObject;

/**
 * Unity LevelPlay Mediation Manager (SDK 9.8.0) for JARVIS AI.
 * Only public client App Key and Ad Unit IDs are bundled in the APK.
 */
public class LevelPlayAdsManager {

    public static final String APP_KEY = "2aa4dd1b5";
    public static final String BANNER_AD_UNIT_ID = "pgcev11mfoocudbu";
    public static final String INTERSTITIAL_AD_UNIT_ID = "k4ygg5dnukvsvv79";
    public static final String REWARDED_AD_UNIT_ID = "pfv4itwlyb0wktpv";

    private static final long INTERSTITIAL_COOLDOWN_MS = 120_000L;
    private static final String REMOTE_ADS_CONFIG_URL = "https://ik7800239-ui.github.io/Jarvis-app/ads-config.js";

    private final Activity activity;
    private final StudioPrefs prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private FrameLayout bannerContainer;
    private LevelPlayBannerAdView bannerAdView;
    private LevelPlayInterstitialAd interstitialAd;
    private LevelPlayRewardedAd rewardedAd;

    private volatile boolean initialized = false;
    private volatile boolean initializing = false;
    private volatile boolean destroyed = false;
    private volatile boolean bannerLoaded = false;
    private volatile boolean interstitialLoaded = false;
    private volatile boolean rewardedLoaded = false;
    private volatile String lastStatus = "Initializing LevelPlay...";
    private volatile long lastInterstitialShownMs = 0L;
    private volatile String cachedGaid = "";
    private volatile int lastBannerErrCode = 0;
    private volatile int lastInterstitialErrCode = 0;
    private volatile int lastRewardedErrCode = 0;
    private volatile boolean sponsorFallbackShowing = false;
    private volatile String remoteSponsorUrl = "";
    private TextView sponsorStripView;

    private int bannerRetryAttempt = 0;
    private int interstitialRetryAttempt = 0;
    private int rewardedRetryAttempt = 0;

    private Runnable pendingRewardEarned;
    private Runnable pendingRewardFailed;
    private Runnable statusListener;

    public LevelPlayAdsManager(Activity activity, StudioPrefs prefs) {
        this.activity = activity;
        this.prefs = prefs;
    }

    public void setStatusListener(Runnable listener) {
        this.statusListener = listener;
    }

    private boolean isActivityAlive() {
        return !destroyed && activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }

    private long nextRetryDelayMs(int attempt) {
        return Math.min(60_000L, 12_000L * (1L << Math.min(3, Math.max(0, attempt))));
    }

    private void fetchGaidAsync() {
        if (!cachedGaid.isEmpty() || activity == null) return;
        new Thread(() -> {
            try {
                AdvertisingIdClient.Info info = AdvertisingIdClient.getAdvertisingIdInfo(activity.getApplicationContext());
                if (info != null && info.getId() != null && !info.getId().trim().isEmpty()) {
                    cachedGaid = info.getId().trim();
                    notifyChanged();
                }
            } catch (Throwable ignored) {}
        }, "jarvis-gaid").start();
    }

    private String formatAdError(String unitLabel, LevelPlayAdError error) {
        int code = error != null ? error.getErrorCode() : 0;
        String msg = error != null && error.getErrorMessage() != null ? error.getErrorMessage().trim() : "";
        if (msg.length() > 70) msg = msg.substring(0, 70);
        if (code == 509) {
            return unitLabel + ": No Fill (509) — Test Suite ON करें या Dashboard में GAID/Store App लिंक करें";
        }
        return unitLabel + ": Waiting fill (code " + code + (msg.isEmpty() ? ")" : " • " + msg + ")");
    }

    private String effectiveSponsorUrl() {
        String manual = prefs != null ? prefs.getSponsorAdUrl().trim() : "";
        return !manual.isEmpty() ? manual : remoteSponsorUrl;
    }

    private void syncRemoteAdsConfigAsync() {
        new Thread(() -> {
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(REMOTE_ADS_CONFIG_URL).openConnection();
                c.setConnectTimeout(4500);
                c.setReadTimeout(4500);
                c.setUseCaches(false);
                if (c.getResponseCode() == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line).append('\n');
                    }
                    String body = sb.toString();
                    java.util.regex.Matcher m1 = java.util.regex.Pattern.compile("monetagDirectLinkUrl\\s*:\\s*\"(https?://[^\"]+)\"").matcher(body);
                    java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("directLinkUrl\\s*:\\s*\"(https?://[^\"]+)\"").matcher(body);
                    String found = m1.find() ? m1.group(1).trim() : (m2.find() ? m2.group(1).trim() : "");
                    if (!found.isEmpty()) {
                        remoteSponsorUrl = found;
                        mainHandler.post(() -> {
                            updateSponsorFallbackView();
                            notifyChanged();
                        });
                    }
                }
            } catch (Throwable ignored) {}
        }, "jarvis-ads-sync").start();
    }

    private void updateSponsorFallbackView() {
        if (bannerContainer == null || !isActivityAlive()) return;
        String sponsorUrl = effectiveSponsorUrl();
        if (bannerLoaded || sponsorUrl.isEmpty()) {
            if (sponsorStripView != null) sponsorStripView.setVisibility(View.GONE);
            sponsorFallbackShowing = false;
            setBannerContainerExpanded(bannerLoaded);
            return;
        }
        if (sponsorStripView == null) {
            sponsorStripView = new TextView(activity);
            sponsorStripView.setText("Sponsored • Tap to Claim Bonus Offer & Support JARVIS AI  ↗");
            sponsorStripView.setTextColor(Color.parseColor("#E2E8F0"));
            sponsorStripView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            sponsorStripView.setGravity(Gravity.CENTER);
            sponsorStripView.setPadding(24, 18, 24, 18);
            sponsorStripView.setBackgroundColor(Color.parseColor("#0F172A"));
            sponsorStripView.setOnClickListener(v -> {
                String u = effectiveSponsorUrl();
                if (!u.isEmpty()) {
                    try {
                        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(u));
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        activity.startActivity(i);
                    } catch (Throwable ignored) {}
                }
            });
            bannerContainer.addView(sponsorStripView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        }
        sponsorStripView.setVisibility(View.VISIBLE);
        sponsorFallbackShowing = true;
        setBannerContainerExpanded(true);
    }

    private void setBannerContainerExpanded(boolean expanded) {
        if (bannerContainer == null) return;
        ViewGroup.LayoutParams lp = bannerContainer.getLayoutParams();
        if (lp != null) {
            lp.width = LinearLayout.LayoutParams.MATCH_PARENT;
            lp.height = expanded ? LinearLayout.LayoutParams.WRAP_CONTENT : 1;
            bannerContainer.setLayoutParams(lp);
        }
        bannerContainer.setVisibility(expanded ? View.VISIBLE : View.INVISIBLE);
    }

    public void init(FrameLayout container) {
        this.bannerContainer = container;
        fetchGaidAsync();
        syncRemoteAdsConfigAsync();
        if (destroyed || initialized || initializing) return;
        initializing = true;
        try {
            LevelPlay.setConsent(true);
            LevelPlay.setAdaptersDebug(true);
            if (prefs != null && prefs.isAdsTestSuiteEnabled()) {
                LevelPlay.setMetaData("is_test_suite", "enable");
            }
            LevelPlayInitRequest req = new LevelPlayInitRequest.Builder(APP_KEY)
                .withUserId("jarvis_" + Math.abs((activity.getPackageName() + BuildConfigCompat.deviceTag()).hashCode()))
                .build();

            LevelPlay.init(activity, req, new LevelPlayInitListener() {
                @Override
                public void onInitSuccess(LevelPlayConfiguration configuration) {
                    initialized = true;
                    initializing = false;
                    lastStatus = "Connected (LevelPlay " + safeSdkVersion() + ")";
                    try { LevelPlay.validateIntegration(activity.getApplicationContext()); } catch (Throwable ignored) {}
                    mainHandler.post(() -> {
                        if (!isActivityAlive()) return;
                        setupBanner();
                        setupInterstitial();
                        setupRewarded();
                        notifyChanged();
                    });
                }

                @Override
                public void onInitFailed(LevelPlayInitError error) {
                    initialized = false;
                    initializing = false;
                    lastStatus = "Init retry queued: " + (error != null ? error.getErrorMessage() : "network");
                    notifyChanged();
                    mainHandler.postDelayed(() -> {
                        if (isActivityAlive()) init(bannerContainer);
                    }, 18_000L);
                }
            });
        } catch (Throwable t) {
            initializing = false;
            lastStatus = "Ads standby: " + t.getMessage();
            notifyChanged();
        }
    }

    private void setupBanner() {
        if (bannerContainer == null || !isActivityAlive()) return;
        try {
            if (bannerAdView != null) {
                bannerAdView.destroy();
                bannerAdView = null;
            }
            bannerContainer.removeAllViews();
            sponsorStripView = null;

            LevelPlayAdSize adSize = null;
            try { adSize = LevelPlayAdSize.createAdaptiveAdSize(activity); } catch (Throwable ignored) {}
            if (adSize == null || adSize.getWidth() <= 0 || adSize.getHeight() <= 0) {
                adSize = LevelPlayAdSize.BANNER;
            }

            LevelPlayBannerAdView.Config cfg = new LevelPlayBannerAdView.Config.Builder()
                .setAdSize(adSize)
                .setPlacementName("jarvis_main_banner")
                .build();

            bannerAdView = new LevelPlayBannerAdView(activity, BANNER_AD_UNIT_ID, cfg);
            bannerAdView.setBannerListener(new LevelPlayBannerAdViewListener() {
                @Override
                public void onAdLoaded(LevelPlayAdInfo adInfo) {
                    bannerLoaded = true;
                    lastBannerErrCode = 0;
                    bannerRetryAttempt = 0;
                    lastStatus = "Active • Live Ads Ready";
                    mainHandler.post(() -> {
                        updateSponsorFallbackView();
                        if (bannerContainer != null && isActivityAlive()) {
                            setBannerContainerExpanded(true);
                        }
                        notifyChanged();
                    });
                }

                @Override
                public void onAdLoadFailed(LevelPlayAdError error) {
                    bannerLoaded = false;
                    lastBannerErrCode = error != null ? error.getErrorCode() : 0;
                    lastStatus = formatAdError("Banner", error);
                    long delay = nextRetryDelayMs(bannerRetryAttempt++);
                    mainHandler.post(() -> {
                        updateSponsorFallbackView();
                        notifyChanged();
                    });
                    mainHandler.postDelayed(() -> {
                        if (isActivityAlive() && bannerAdView != null && !bannerLoaded) {
                            try { bannerAdView.loadAd(); } catch (Throwable ignored) {}
                        }
                    }, delay);
                }
            });

            bannerContainer.addView(bannerAdView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
            updateSponsorFallbackView();
            bannerAdView.loadAd();
        } catch (Throwable ignored) {}
    }

    private void setupInterstitial() {
        try {
            interstitialAd = new LevelPlayInterstitialAd(INTERSTITIAL_AD_UNIT_ID);
            interstitialAd.setListener(new LevelPlayInterstitialAdListener() {
                @Override
                public void onAdLoaded(LevelPlayAdInfo adInfo) {
                    interstitialLoaded = true;
                    lastInterstitialErrCode = 0;
                    interstitialRetryAttempt = 0;
                    notifyChanged();
                }

                @Override
                public void onAdLoadFailed(LevelPlayAdError error) {
                    interstitialLoaded = false;
                    lastInterstitialErrCode = error != null ? error.getErrorCode() : 0;
                    if (!bannerLoaded) lastStatus = formatAdError("Interstitial", error);
                    long delay = nextRetryDelayMs(interstitialRetryAttempt++);
                    notifyChanged();
                    mainHandler.postDelayed(() -> {
                        if (isActivityAlive() && interstitialAd != null && !interstitialAd.isAdReady()) {
                            try { interstitialAd.loadAd(); } catch (Throwable ignored) {}
                        }
                    }, delay);
                }

                @Override
                public void onAdDisplayed(LevelPlayAdInfo adInfo) {
                    lastInterstitialShownMs = System.currentTimeMillis();
                }

                @Override
                public void onAdClosed(LevelPlayAdInfo adInfo) {
                    interstitialLoaded = false;
                    try { if (interstitialAd != null) interstitialAd.loadAd(); } catch (Throwable ignored) {}
                    notifyChanged();
                }

                @Override
                public void onAdDisplayFailed(LevelPlayAdError error, LevelPlayAdInfo adInfo) {
                    interstitialLoaded = false;
                    try { if (interstitialAd != null) interstitialAd.loadAd(); } catch (Throwable ignored) {}
                    notifyChanged();
                }
            });
            interstitialAd.loadAd();
        } catch (Throwable ignored) {}
    }

    private void setupRewarded() {
        try {
            rewardedAd = new LevelPlayRewardedAd(REWARDED_AD_UNIT_ID);
            rewardedAd.setListener(new LevelPlayRewardedAdListener() {
                @Override
                public void onAdLoaded(LevelPlayAdInfo adInfo) {
                    rewardedLoaded = true;
                    lastRewardedErrCode = 0;
                    rewardedRetryAttempt = 0;
                    notifyChanged();
                }

                @Override
                public void onAdLoadFailed(LevelPlayAdError error) {
                    rewardedLoaded = false;
                    lastRewardedErrCode = error != null ? error.getErrorCode() : 0;
                    if (!bannerLoaded) lastStatus = formatAdError("Rewarded", error);
                    long delay = nextRetryDelayMs(rewardedRetryAttempt++);
                    notifyChanged();
                    mainHandler.postDelayed(() -> {
                        if (isActivityAlive() && rewardedAd != null && !rewardedAd.isAdReady()) {
                            try { rewardedAd.loadAd(); } catch (Throwable ignored) {}
                        }
                    }, delay);
                }

                @Override
                public void onAdDisplayed(LevelPlayAdInfo adInfo) {}

                @Override
                public void onAdRewarded(LevelPlayReward reward, LevelPlayAdInfo adInfo) {
                    prefs.addAdBonusCredits(1);
                    Runnable cb = pendingRewardEarned;
                    pendingRewardEarned = null;
                    pendingRewardFailed = null;
                    if (cb != null) mainHandler.post(cb);
                    notifyChanged();
                }

                @Override
                public void onAdClosed(LevelPlayAdInfo adInfo) {
                    rewardedLoaded = false;
                    try { if (rewardedAd != null) rewardedAd.loadAd(); } catch (Throwable ignored) {}
                    notifyChanged();
                }

                @Override
                public void onAdDisplayFailed(LevelPlayAdError error, LevelPlayAdInfo adInfo) {
                    rewardedLoaded = false;
                    Runnable failCb = pendingRewardFailed;
                    pendingRewardEarned = null;
                    pendingRewardFailed = null;
                    if (failCb != null) mainHandler.post(failCb);
                    try { if (rewardedAd != null) rewardedAd.loadAd(); } catch (Throwable ignored) {}
                    notifyChanged();
                }
            });
            rewardedAd.loadAd();
        } catch (Throwable ignored) {}
    }

    public boolean showRewarded(Runnable onEarned, Runnable onNotReady) {
        if (!initialized) init(bannerContainer);
        try {
            if (rewardedAd != null && rewardedAd.isAdReady() && isActivityAlive()) {
                this.pendingRewardEarned = onEarned;
                this.pendingRewardFailed = onNotReady;
                rewardedAd.showAd(activity, "cineforge_hd_boost");
                return true;
            }
            if (rewardedAd != null) rewardedAd.loadAd();
        } catch (Throwable ignored) {}
        if (onNotReady != null) mainHandler.post(onNotReady);
        return false;
    }

    public boolean showInterstitialIfReady() {
        return showInterstitialWithPlacement("cineforge_render_complete", true);
    }

    public boolean showInterstitialExplicit(Runnable onNotReady) {
        boolean shown = showInterstitialWithPlacement("manual_preview", false);
        if (!shown && onNotReady != null) mainHandler.post(onNotReady);
        return shown;
    }

    public boolean showInterstitialWithPlacement(String placement, boolean enforceCooldown) {
        long now = System.currentTimeMillis();
        if (!initialized) init(bannerContainer);
        if (!isActivityAlive() || JarvisForegroundService.isLiveCallActive()) return false;
        if (enforceCooldown && (now - lastInterstitialShownMs < INTERSTITIAL_COOLDOWN_MS)) return false;
        try {
            if (interstitialAd != null && interstitialAd.isAdReady()) {
                lastInterstitialShownMs = now;
                interstitialAd.showAd(activity, placement);
                return true;
            }
            if (interstitialAd != null) interstitialAd.loadAd();
        } catch (Throwable ignored) {}
        return false;
    }

    public void launchTestSuite() {
        try {
            if (!isActivityAlive()) return;
            boolean alreadyEnabled = prefs != null && prefs.isAdsTestSuiteEnabled();
            if (!alreadyEnabled && prefs != null) {
                prefs.setAdsTestSuiteEnabled(true);
                LevelPlay.setMetaData("is_test_suite", "enable");
            }
            if (!initialized) {
                init(bannerContainer);
            }
            LevelPlay.launchTestSuite(activity.getApplicationContext());
            notifyChanged();
        } catch (Throwable t) {
            lastStatus = "Inspector note: " + t.getMessage();
            notifyChanged();
        }
    }

    public void pauseBanner() {
        try { if (bannerAdView != null) bannerAdView.pauseAutoRefresh(); } catch (Throwable ignored) {}
    }

    public void reloadAllAds() {
        bannerRetryAttempt = 0;
        interstitialRetryAttempt = 0;
        rewardedRetryAttempt = 0;
        lastStatus = "Reloading LevelPlay ad units...";
        updateSponsorFallbackView();
        notifyChanged();
        if (!initialized) {
            if (!initializing && bannerContainer != null) init(bannerContainer);
            return;
        }
        mainHandler.post(() -> {
            if (!isActivityAlive()) return;
            try {
                if (bannerAdView == null) setupBanner();
                else if (!bannerLoaded) bannerAdView.loadAd();
            } catch (Throwable ignored) {}
            try {
                if (interstitialAd == null) setupInterstitial();
                else if (!interstitialAd.isAdReady()) interstitialAd.loadAd();
            } catch (Throwable ignored) {}
            try {
                if (rewardedAd == null) setupRewarded();
                else if (!rewardedAd.isAdReady()) rewardedAd.loadAd();
            } catch (Throwable ignored) {}
            notifyChanged();
        });
    }

    public void resumeBanner() {
        try {
            if (!initialized && !initializing && bannerContainer != null) {
                init(bannerContainer);
                return;
            }
            if (bannerAdView != null) {
                bannerAdView.resumeAutoRefresh();
                if (!bannerLoaded) bannerAdView.loadAd();
            }
        } catch (Throwable ignored) {}
    }

    public void destroy() {
        destroyed = true;
        mainHandler.removeCallbacksAndMessages(null);
        try { if (bannerAdView != null) bannerAdView.destroy(); } catch (Throwable ignored) {}
        bannerAdView = null;
    }

    public JSONObject getStatusJson() {
        JSONObject j = new JSONObject();
        try {
            j.put("sdkVersion", safeSdkVersion());
            j.put("appKey", APP_KEY);
            j.put("initialized", initialized);
            j.put("bannerLoaded", bannerLoaded);
            j.put("interstitialReady", interstitialAd != null && interstitialAd.isAdReady());
            j.put("rewardedReady", rewardedAd != null && rewardedAd.isAdReady());
            j.put("bonusCredits", prefs.getAdBonusCredits());
            j.put("testSuiteEnabled", prefs != null && prefs.isAdsTestSuiteEnabled());
            j.put("gaid", cachedGaid);
            j.put("sponsorAdUrl", effectiveSponsorUrl());
            j.put("sponsorFallbackActive", sponsorFallbackShowing);
            j.put("bannerErrCode", lastBannerErrCode);
            j.put("interstitialErrCode", lastInterstitialErrCode);
            j.put("rewardedErrCode", lastRewardedErrCode);
            j.put("status", lastStatus);
        } catch (Exception ignored) {}
        return j;
    }

    private String safeSdkVersion() {
        try { return LevelPlay.getSdkVersion(); } catch (Throwable t) { return "9.8.0"; }
    }

    private void notifyChanged() {
        if (statusListener != null && isActivityAlive()) mainHandler.post(statusListener);
    }

    private static final class BuildConfigCompat {
        static String deviceTag() {
            return android.os.Build.MODEL + "_" + android.os.Build.MANUFACTURER;
        }
    }
}
