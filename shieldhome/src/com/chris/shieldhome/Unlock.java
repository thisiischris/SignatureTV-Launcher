package com.chris.shieldhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import com.android.billingclient.api.*;
import java.util.Collections;
import java.util.List;

/** Owns the one-time Signature TV Play purchase and its separately cached entitlement. */
class Unlock implements PurchasesUpdatedListener {
    static final String PRODUCT_ID="signature_tv_unlock", PREFS="unlock", PREF_ON="on";
    static final String INAPP=BillingClient.ProductType.INAPP;
    static final long RETRY_MS=60000;
    final MainActivity a;
    final SharedPreferences prefs;
    final Handler h=new Handler(Looper.getMainLooper());
    BillingClient client;
    ProductDetails details;
    String price;
    boolean connected, unavailable, pending;
    boolean entitled;
    Runnable retry;

    Unlock(MainActivity a){
        this.a=a; prefs=a.getSharedPreferences(PREFS,Context.MODE_PRIVATE); entitled=BuildFlags.DEV||prefs.getBoolean(PREF_ON,false);
        if(BuildFlags.DEV)return; // dev builds: unlock owned, no Play Billing connection
        client=BillingClient.newBuilder(a).setListener(this).enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()).build();
    }
    boolean on(){ return entitled; }
    String status(){ if(entitled)return "Unlocked"; if(pending)return "Pending"; if(unavailable)return "Unavailable"; return price==null?"…":price; }
    void connect(){
        if(connected||client==null||client.getConnectionState()==BillingClient.ConnectionState.CONNECTING)return;
        if(retry!=null){h.removeCallbacks(retry);retry=null;}
        client.startConnection(new BillingClientStateListener(){
            @Override public void onBillingSetupFinished(BillingResult r){
                if(client==null)return;
                if(r.getResponseCode()!=BillingClient.BillingResponseCode.OK){connected=false;unavailable=true;refreshRows();scheduleRetry();return;}
                connected=true; unavailable=false; queryDetails(); queryPurchases();
            }
            @Override public void onBillingServiceDisconnected(){connected=false;details=null;price=null;scheduleRetry();refreshRows();}
        });
    }
    void scheduleRetry(){ if(retry==null) { retry=()->{retry=null;connect();}; h.postDelayed(retry,RETRY_MS); } }
    void onResume(){ if(client==null)return; if(connected&&client.isReady())queryPurchases(); else connect(); }
    void queryDetails(){
        QueryProductDetailsParams p=QueryProductDetailsParams.newBuilder().setProductList(Collections.singletonList(QueryProductDetailsParams.Product.newBuilder().setProductId(PRODUCT_ID).setProductType(INAPP).build())).build();
        client.queryProductDetailsAsync(p,(r,result)->{
            List<ProductDetails> list=result==null?Collections.emptyList():result.getProductDetailsList();
            details=list.isEmpty()?null:list.get(0);
            ProductDetails.OneTimePurchaseOfferDetails offer=details==null?null:details.getOneTimePurchaseOfferDetails();
            price=offer==null?null:offer.getFormattedPrice(); unavailable=details==null||price==null;
            refreshRows();
        });
    }
    void queryPurchases(){ if(client==null||!connected||!client.isReady())return; client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(INAPP).build(),(r,list)->{if(client==null)return; if(r.getResponseCode()==BillingClient.BillingResponseCode.OK)process(list);else if(unavailable(r.getResponseCode())){unavailable=true;refreshRows();}}); }
    boolean unavailable(int code){ return code==BillingClient.BillingResponseCode.BILLING_UNAVAILABLE||code==BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE||code==BillingClient.BillingResponseCode.FEATURE_NOT_SUPPORTED||code==BillingClient.BillingResponseCode.DEVELOPER_ERROR||code==BillingClient.BillingResponseCode.ITEM_UNAVAILABLE; }
    void process(List<Purchase> purchases){
        boolean owned=false, wait=false;
        for(Purchase p:purchases){
            if(!p.getProducts().contains(PRODUCT_ID))continue;
            if(p.getPurchaseState()==Purchase.PurchaseState.PURCHASED){owned=true;if(!p.isAcknowledged())acknowledge(p);}
            else if(p.getPurchaseState()==Purchase.PurchaseState.PENDING)wait=true;
        }
        pending=wait; setEntitled(owned);
    }
    void acknowledge(Purchase p){if(client==null)return;client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.getPurchaseToken()).build(),r->{if(r.getResponseCode()!=BillingClient.BillingResponseCode.OK)android.util.Log.w("ShieldHome","purchase acknowledgement failed");});}
    void setEntitled(boolean on){ if(entitled!=on){entitled=on;prefs.edit().putBoolean(PREF_ON,on).apply();flipped();}else refreshRows(); }
    void flipped(){ a.h.post(a::unlockChanged); }
    void refreshRows(){ a.h.post(()->{if(a.launcher!=null)a.launcher.reload();}); }
    @Override public void onPurchasesUpdated(BillingResult r,List<Purchase> purchases){
        int code=r.getResponseCode();
        if(code==BillingClient.BillingResponseCode.OK){boolean found=false;if(purchases!=null)for(Purchase p:purchases)if(p.getProducts().contains(PRODUCT_ID)){found=true;break;}if(found)process(purchases);else queryPurchases();}
        else if(code==BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED)queryPurchases();
        else if(code!=BillingClient.BillingResponseCode.USER_CANCELED)android.util.Log.w("ShieldHome","purchase update failed: "+code);
    }
    void buy(){ if(client==null)return; if(!connected||details==null){connect();return;} BillingFlowParams p=BillingFlowParams.newBuilder().setProductDetailsParamsList(Collections.singletonList(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).build())).build(); client.launchBillingFlow(a,p); }
    void onDestroy(){ if(retry!=null)h.removeCallbacks(retry); if(client!=null)client.endConnection();client=null;connected=false; }
}
