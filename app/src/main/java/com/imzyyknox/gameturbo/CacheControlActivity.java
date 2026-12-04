package com.imzyyknox.gameturbo;

import android.app.Activity;
import android.app.AppOpsManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.os.storage.StorageManager;
import java.util.*;
import rikka.shizuku.Shizuku;

/** Targeted cache manager. The current app package is excluded in both inventory and execution. */
public class CacheControlActivity extends Activity {
    private final int CY=0xFF53E9FF, MUTED=0xFF91A4B8;
    private LinearLayout list;
    private EditText search;
    private TextView summary;
    private Button clearOther;
    private final ArrayList<AppEntry> apps = new ArrayList<>();
    private volatile boolean scanRunning, cleanupRunning, activityDestroyed;

    private static class AppEntry {
        final String label, pkg;
        final long cache;
        AppEntry(String l,String p,long c){label=l;pkg=p;cache=c;}
    }

    private int dp(int v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}
    private GradientDrawable panel(){GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xFF102237,0xFF09121E});d.setCornerRadius(dp(16));d.setStroke(dp(1),0x3353E9FF);return d;}
    private TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));return t;}

    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().setStatusBarColor(0xFF050A12);getWindow().setNavigationBarColor(0xFF050A12);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(16),dp(16),dp(16),dp(16));root.setBackgroundColor(0xFF050A12);
        TextView title=text("CACHE CONTROL CENTER",18,0xFFFFFFFF,true);title.setLetterSpacing(.08f);root.addView(title);
        TextView sub=text("OTHER APPS ONLY • KNOX EXCLUDED",9,CY,true);sub.setPadding(0,dp(4),0,dp(12));root.addView(sub);
        LinearLayout notice=new LinearLayout(this);notice.setOrientation(LinearLayout.VERTICAL);notice.setPadding(dp(13),dp(12),dp(13),dp(12));notice.setBackground(panel());
        notice.addView(text("SAFE TARGETED CLEANUP",12,CY,true));
        notice.addView(text("Game Turbo selalu dikecualikan. Pembersihan memakai Shizuku per paket dengan opsi cache-only; data aplikasi, akun, dan game tidak dihapus. Tidak ada dialog clear-cache global atau izin Akses semua file.",10,0xFFD0DCE8,false));root.addView(notice);
        clearOther=new Button(this);clearOther.setText("CLEAR CACHE • OTHER APPS ONLY");clearOther.setOnClickListener(v->clearOtherAppsCache());root.addView(clearOther,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout actions=new LinearLayout(this);actions.setOrientation(LinearLayout.HORIZONTAL);
        Button access=new Button(this);access.setText("USAGE ACCESS");access.setOnClickListener(v->{try{startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));}catch(Exception e){Toast.makeText(this,"Pengaturan Usage Access tidak tersedia",Toast.LENGTH_SHORT).show();}});actions.addView(access,new LinearLayout.LayoutParams(0,-2,1));
        Button scan=new Button(this);scan.setText("SCAN APPS");scan.setOnClickListener(v->scanApps());LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(0,-2,1);sp.leftMargin=dp(6);actions.addView(scan,sp);root.addView(actions);
        search=new EditText(this);search.setSingleLine(true);search.setTextColor(0xFFFFFFFF);search.setHintTextColor(MUTED);search.setHint("Cari aplikasi...");root.addView(search);
        summary=text("Menunggu pemindaian...",10,MUTED,false);root.addView(summary);
        ScrollView scroll=new ScrollView(this);list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);scroll.addView(list);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){render(s.toString());}public void afterTextChanged(android.text.Editable e){}});
        setContentView(root);scanApps();
    }

    private boolean hasUsageAccess(){
        try{AppOpsManager ops=(AppOpsManager)getSystemService(APP_OPS_SERVICE);return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,android.os.Process.myUid(),getPackageName())==AppOpsManager.MODE_ALLOWED;}
        catch(Exception e){return false;}
    }

    private String size(long b){if(b<1024)return b+" B";if(b<1024L*1024)return String.format(Locale.US,"%.1f KB",b/1024d);if(b<1024L*1024*1024)return String.format(Locale.US,"%.1f MB",b/(1024d*1024));return String.format(Locale.US,"%.2f GB",b/(1024d*1024*1024));}

    private void scanApps(){
        if(scanRunning)return;
        if(!hasUsageAccess()){summary.setText("Usage Access belum aktif. Aktifkan melalui tombol di atas, lalu tekan SCAN APPS.");apps.clear();render("");return;}
        scanRunning=true;summary.setText("Memindai aplikasi lain di latar belakang...");
        Thread worker=new Thread(()->{
            ArrayList<AppEntry> found=new ArrayList<>();long total=0;int failed=0;
            try{
                PackageManager pm=getPackageManager();StorageStatsManager sm=(StorageStatsManager)getSystemService(STORAGE_STATS_SERVICE);
                List<ApplicationInfo> installed=pm.getInstalledApplications(0);
                for(ApplicationInfo info:installed){
                    if(activityDestroyed)break;
                    if(info==null||info.packageName==null||info.packageName.equals(getPackageName()))continue;
                    try{StorageStats st=sm.queryStatsForPackage(StorageManager.UUID_DEFAULT,info.packageName,android.os.Process.myUserHandle());long cache=st.getCacheBytes();if(cache>0){found.add(new AppEntry(String.valueOf(info.loadLabel(pm)),info.packageName,cache));total+=cache;}}
                    catch(Exception e){failed++;}
                }
                Collections.sort(found,(a,b)->Long.compare(b.cache,a.cache));
            }catch(Throwable ignored){}
            final long totalBytes=total;final int failedCount=failed;
            runOnUiThread(()->{scanRunning=false;if(activityDestroyed||isFinishing())return;apps.clear();apps.addAll(found);summary.setText(found.size()+" aplikasi lain dipindai • cache terukur "+size(totalBytes)+(failedCount>0?" • "+failedCount+" tidak terbaca":""));render(search==null?"":search.getText().toString());});
        },"knox-cache-inventory");worker.setDaemon(true);worker.start();
    }

    private void clearOtherAppsCache(){
        if(cleanupRunning){return;}
        if(!hasUsageAccess()){summary.setText("Aktifkan Usage Access untuk membaca cache aplikasi lain.");try{startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));}catch(Exception ignored){}return;}
        if(!ShizukuEngine.hasPermission()){
            try{if(ShizukuEngine.isRunning()){Shizuku.requestPermission(ShizukuEngine.REQUEST_CODE);summary.setText("Setujui permintaan Shizuku, lalu tekan CLEAR CACHE lagi.");}else summary.setText("Jalankan Shizuku dan aktifkan izin KNOX terlebih dahulu.");}
            catch(Throwable error){summary.setText("Shizuku tidak tersedia: "+ShizukuEngine.describeError(error));}
            return;
        }
        ArrayList<AppEntry> targets=new ArrayList<>();
        for(AppEntry entry:new ArrayList<>(apps)){if(entry!=null&&!entry.pkg.equals(getPackageName())&&entry.cache>=64L*1024)targets.add(entry);}
        if(targets.isEmpty()){summary.setText("Tidak ada cache aplikasi lain yang memenuhi batas minimum. Tekan SCAN APPS.");return;}
        cleanupRunning=true;clearOther.setEnabled(false);summary.setText("Membersihkan cache aplikasi lain: 0/"+targets.size());
        Thread worker=new Thread(()->{
            int success=0,failed=0,processed=0;String lastError="";
            try {
                for(AppEntry entry:targets){
                    if(activityDestroyed)break;
                    processed++;
                    try{
                        if(entry.pkg.equals(getPackageName()))throw new SecurityException("Game Turbo dikecualikan");
                        ShizukuEngine.Result result=ShizukuEngine.clearPackageCache(CacheControlActivity.this,entry.pkg);
                        if(result.isSuccess())success++;else{failed++;lastError=result.message();}
                    }catch(Throwable error){failed++;lastError=ShizukuEngine.describeError(error);}
                    if(processed==1||processed%5==0||processed==targets.size()){
                        final int done=processed,total=targets.size();
                        runOnUiThread(()->{if(!activityDestroyed)summary.setText("Membersihkan aplikasi lain: "+done+"/"+total);});
                    }
                }
            } finally {
                final int good=success,bad=failed,finished=processed;final String detail=lastError;
                runOnUiThread(()->{
                    cleanupRunning=false;
                    if(activityDestroyed)return;
                    clearOther.setEnabled(true);
                    summary.setText("Selesai • "+good+" berhasil • "+bad+" gagal • "+finished+" diproses"+(detail.isEmpty()?"":" • "+detail));
                    scanApps();
                });
            }
        },"knox-targeted-cache-clean");worker.setDaemon(true);worker.start();
    }

    private void render(String filter){
        if(list==null)return;list.removeAllViews();int shown=0;String q=filter.toLowerCase(Locale.ROOT);
        for(AppEntry a:apps){if(!a.label.toLowerCase(Locale.ROOT).contains(q)&&!a.pkg.toLowerCase(Locale.ROOT).contains(q))continue;
            if(a.pkg.equals(getPackageName()))continue;
            LinearLayout item=new LinearLayout(this);item.setOrientation(LinearLayout.HORIZONTAL);item.setGravity(Gravity.CENTER_VERTICAL);item.setPadding(dp(10),dp(8),dp(8),dp(8));item.setBackground(panel());
            LinearLayout names=new LinearLayout(this);names.setOrientation(LinearLayout.VERTICAL);names.addView(text(a.label,12,0xFFFFFFFF,true));names.addView(text(a.pkg+" • Cache: "+size(a.cache),8,MUTED,false));item.addView(names,new LinearLayout.LayoutParams(0,-2,1));
            Button manage=new Button(this);manage.setText("MANAGE");manage.setOnClickListener(v->openAppStorage(a.pkg));item.addView(manage);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(7);list.addView(item,lp);shown++;
        }
        if(shown==0)list.addView(text(apps.isEmpty()?"Belum ada data. Aktifkan Usage Access dan scan ulang.":"Tidak ada aplikasi yang cocok.",11,MUTED,false));
    }

    @Override protected void onDestroy(){activityDestroyed=true;super.onDestroy();}

    private void openAppStorage(String pkg){
        if(pkg==null||pkg.isEmpty()||pkg.equals(getPackageName()))return;
        try{startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+pkg)));}
        catch(Exception e){Toast.makeText(this,"Halaman penyimpanan aplikasi tidak tersedia",Toast.LENGTH_SHORT).show();}
    }
}
