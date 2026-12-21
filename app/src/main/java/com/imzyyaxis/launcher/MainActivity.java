package com.imzyyaxis.launcher;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.content.pm.PackageManager;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

public final class MainActivity extends Activity {
    private static final int REQUEST_SKIN = 4107;
    private static final int REQUEST_RUNTIME = 4108;
    private static final int REQUEST_CURSEFORGE = 4109;
    private static final int REQUEST_OPTIFINE = 4110;
    private static final int REQUEST_MOD_PACKAGE = 4111;
    private static final int REQUEST_MRPACK = 4112;
    private static final int REQUEST_CONTROLS = 4113;
    private static final int REQUEST_INSTANCE_EXPORT = 4114;
    private static final int REQUEST_INSTANCE_IMPORT = 4115;
    private static final int REQUEST_LWJGL_BUNDLE = 4116;
    private static final int REQUEST_BEDROCK_IMPORT = 4121;
    private static final int REQUEST_JAVA_SHADER_PORT = 4122;
    private static final int REQUEST_RESOURCE_PACK = 4117;
    private static final int REQUEST_SHADER_PACK = 4118;
    private String pendingCurseForgeInstance = "";
    private String pendingOptiFineInstance = "";
    private String pendingModInstance = "";
    private String pendingMrpackInstance = "";
    private String pendingResourcePackInstance = "";
    private String pendingShaderPackInstance = "";
    private String pendingControlInstance = "";
    private String pendingExportInstance = "";
    private String pendingBedrockCategory = "addon";
    private WebView webView;
    private AxisBackend backend;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        getWindow().setStatusBarColor(Color.rgb(8, 9, 11));
        getWindow().setNavigationBarColor(Color.rgb(8, 9, 11));
        getWindow().getDecorView().setSystemUiVisibility(0);

        backend = new AxisBackend(getApplicationContext(), (event, payload) -> runOnUiThread(() -> dispatch(event, payload)));
        webView = new WebView(this);
        webView.setBackgroundColor(Color.rgb(8, 9, 11));
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        webView.addJavascriptInterface(new AxisJavascriptBridge(), "AxisNative");
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("file".equalsIgnoreCase(uri.getScheme())) {
                    return !uri.toString().startsWith("file:///android_asset/");
                }
                if ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    } catch (ActivityNotFoundException e) {
                        Toast.makeText(MainActivity.this, "Tidak ada aplikasi untuk membuka tautan ini.", Toast.LENGTH_SHORT).show();
                    }
                }
                return true;
            }
        });
        setContentView(webView);
        webView.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onPause() {
        // Never leave a held movement key or mouse button stuck when Android
        // backgrounds the launcher or changes the window focus.
        AxisNativeEngine.releaseAllGameInput();
        super.onPause();
    }

    private void dispatch(String event, JSONObject payload) {
        runOnUiThread(() -> {
            if (webView == null || payload == null) return;
            String js = "window.AxisApp && window.AxisApp.onNativeEvent(" + JSONObject.quote(event) + "," + payload.toString() + ");";
            webView.evaluateJavascript(js, null);
        });
    }

    private void requestGameNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        runOnUiThread(() -> {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 4120);
            }
        });
    }

    private void requestSkinPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/png");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_SKIN);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "File picker tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestRuntimePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/x-xz", "application/x-compressed-tar", "application/octet-stream"});
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_RUNTIME);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "File picker tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestLwjglNativeBundlePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_LWJGL_BUNDLE);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "File picker tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestCurseForgePicker(String instanceId) {
        pendingCurseForgeInstance = instanceId;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(intent, REQUEST_CURSEFORGE); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, "File picker tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show(); }
    }

    private void requestOptiFinePicker(String instanceId) {
        pendingOptiFineInstance = instanceId;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/java-archive");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/java-archive", "application/octet-stream", "application/zip"});
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(intent, REQUEST_OPTIFINE); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, "File picker tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show(); }
    }

    private void requestModPackagePicker(String instanceId) {
        pendingModInstance = instanceId;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/java-archive", "application/zip", "application/x-zip-compressed", "application/octet-stream"});
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(intent, REQUEST_MOD_PACKAGE); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, "File picker tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show(); }
    }

    private void requestResourcePackPicker(String instanceId) {
        pendingResourcePackInstance = instanceId;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(intent, REQUEST_RESOURCE_PACK); }
        catch (ActivityNotFoundException e) { pendingResourcePackInstance = ""; Toast.makeText(this, "File picker tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show(); }
    }

    private void requestShaderPackPicker(String instanceId) {
        pendingShaderPackInstance = instanceId;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(intent, REQUEST_SHADER_PACK); }
        catch (ActivityNotFoundException e) { pendingShaderPackInstance = ""; Toast.makeText(this, "File picker tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show(); }
    }

    private void requestMrpackPicker(String instanceId) {
        pendingMrpackInstance = instanceId;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/x-modrinth-modpack+zip", "application/zip", "application/octet-stream"});
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(intent, REQUEST_MRPACK); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, "File picker tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show(); }
    }

    private void requestInstanceExport(String instanceId) {
        pendingExportInstance = instanceId;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_TITLE, "IMZYY-AXIS-" + instanceId + ".axisbackup.zip");
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try { startActivityForResult(intent, REQUEST_INSTANCE_EXPORT); }
        catch (ActivityNotFoundException e) { pendingExportInstance = ""; Toast.makeText(this, "Penyimpanan file tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show(); }
    }

    private void requestInstanceImport() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(intent, REQUEST_INSTANCE_IMPORT); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, "File picker tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show(); }
    }

    private void requestControlLayoutPicker(String instanceId) {
        pendingControlInstance = instanceId;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/json", "application/octet-stream"});
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(intent, REQUEST_CONTROLS); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, "File picker tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show(); }
    }

    private void requestBedrockImportPicker(String category) {
        pendingBedrockCategory = category == null ? "addon" : category;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/octet-stream", "application/zip", "application/x-zip-compressed",
                "application/x-mcworld", "application/x-mcpack", "application/x-mcaddon"
        });
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(intent, REQUEST_BEDROCK_IMPORT); }
        catch (ActivityNotFoundException exception) {
            Toast.makeText(this, "File picker tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestJavaShaderPortPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(intent, REQUEST_JAVA_SHADER_PORT); }
        catch (ActivityNotFoundException exception) {
            Toast.makeText(this, "File picker tidak tersedia di perangkat ini.", Toast.LENGTH_SHORT).show();
        }
    }

    private void handleBedrockImport(Uri uri, int resultFlags) {
        final String displayName = BedrockContentManager.queryDisplayName(getContentResolver(), uri);
        final String expectedCategory = pendingBedrockCategory;
        BedrockContentManager.persistReadPermission(this, uri, resultFlags);
        new Thread(() -> {
            BedrockPackValidator.Result validation;
            try (java.io.InputStream input = getContentResolver().openInputStream(uri)) {
                validation = BedrockPackValidator.validate(input, displayName, getCacheDir());
            } catch (Exception exception) {
                validation = null;
            }
            final BedrockPackValidator.Result checked = validation;
            runOnUiThread(() -> {
                JSONObject payload = new JSONObject();
                try {
                    if (checked == null || !checked.valid) {
                        payload.put("ok", false);
                        payload.put("message", checked == null ? "File Bedrock tidak dapat dibaca." : checked.message);
                    } else if (!bedrockCategoryMatches(expectedCategory, checked.kind)) {
                        payload.put("ok", false);
                        payload.put("message", "Jenis file tidak cocok dengan menu impor " + expectedCategory + ". Deteksi: " + checked.kind);
                    } else {
                        payload = BedrockContentManager.openPickedContent(this, uri, displayName, checked);
                        payload.put("validationMessage", checked.message);
                        payload.put("expandedBytes", checked.expandedBytes);
                    }
                } catch (Exception ignored) { }
                dispatch("bedrockImport", payload);
            });
        }, "axis-bedrock-import-validator").start();
    }

    private boolean bedrockCategoryMatches(String expected, String actual) {
        if ("world".equals(expected)) return "world".equals(actual) || "world-template".equals(actual);
        if ("resource".equals(expected)) return "resource-or-behavior-pack".equals(actual) || "zip-pack-candidate".equals(actual);
        return "addon".equals(actual) || "resource-or-behavior-pack".equals(actual);
    }

    private void handleJavaShaderPort(Uri uri, int resultFlags) {
        BedrockContentManager.persistReadPermission(this, uri, resultFlags);
        String displayName = BedrockContentManager.queryDisplayName(getContentResolver(), uri);
        new Thread(() -> {
            JSONObject payload = new JSONObject();
            try (java.io.InputStream input = getContentResolver().openInputStream(uri)) {
                BedrockShaderTemplateConverter.Result converted = BedrockShaderTemplateConverter.convert(
                        input, new java.io.File(getCacheDir(), "bedrock-export"), displayName);
                runOnUiThread(() -> {
                    JSONObject opened = BedrockContentManager.openGeneratedMcpack(this, converted.mcpack);
                    try {
                        opened.put("message", converted.message + " " + opened.optString("message", ""));
                        opened.put("shaderProgramsFound", converted.shaderProgramsFound);
                        opened.put("texturesCopied", converted.texturesCopied);
                        opened.put("textureBytes", converted.textureBytes);
                    } catch (Exception ignored) { }
                    dispatch("bedrockShaderPort", opened);
                });
                return;
            } catch (Exception exception) {
                try { payload.put("ok", false); payload.put("message", "Konversi template gagal: " + (exception.getMessage() == null ? "ZIP tidak valid" : exception.getMessage())); }
                catch (Exception ignored) { }
            }
            JSONObject finalPayload = payload;
            runOnUiThread(() -> dispatch("bedrockShaderPort", finalPayload));
        }, "axis-bedrock-shader-port").start();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode == RESULT_OK && data != null && data.getData() != null) {
            if (requestCode == REQUEST_BEDROCK_IMPORT) {
                handleBedrockImport(data.getData(), data.getFlags());
            } else if (requestCode == REQUEST_JAVA_SHADER_PORT) {
                handleJavaShaderPort(data.getData(), data.getFlags());
            } else if (requestCode == REQUEST_SKIN) {
                String result = backend.saveSkin(data.getData());
                dispatch("notice", parseJson(result));
                dispatch("state", backend.getInitialData());
            } else if (requestCode == REQUEST_RUNTIME) {
                backend.importRuntimeAsync(data.getData());
            } else if (requestCode == REQUEST_LWJGL_BUNDLE) {
                backend.importLwjglNativeBundle(data.getData());
            } else if (requestCode == REQUEST_CURSEFORGE) {
                backend.importCurseForgePack(data.getData(), pendingCurseForgeInstance);
                pendingCurseForgeInstance = "";
            } else if (requestCode == REQUEST_OPTIFINE) {
                backend.importOptiFine(data.getData(), pendingOptiFineInstance);
                pendingOptiFineInstance = "";
            } else if (requestCode == REQUEST_MOD_PACKAGE) {
                backend.importModPackage(data.getData(), pendingModInstance);
                pendingModInstance = "";
            } else if (requestCode == REQUEST_MRPACK) {
                backend.importMrpack(data.getData(), pendingMrpackInstance);
                pendingMrpackInstance = "";
            } else if (requestCode == REQUEST_RESOURCE_PACK) {
                backend.importResourcePack(data.getData(), pendingResourcePackInstance);
                pendingResourcePackInstance = "";
            } else if (requestCode == REQUEST_SHADER_PACK) {
                backend.importShaderPack(data.getData(), pendingShaderPackInstance);
                pendingShaderPackInstance = "";
            } else if (requestCode == REQUEST_CONTROLS) {
                backend.importControlLayout(data.getData(), pendingControlInstance);
                pendingControlInstance = "";
            } else if (requestCode == REQUEST_INSTANCE_EXPORT) {
                backend.exportInstanceBackup(pendingExportInstance, data.getData());
                pendingExportInstance = "";
            } else if (requestCode == REQUEST_INSTANCE_IMPORT) {
                backend.importInstanceBackup(data.getData());
            }
        }
    }

    private JSONObject parseJson(String raw) {
        try { return new JSONObject(raw); } catch (Exception e) {
            JSONObject value = new JSONObject();
            try { value.put("message", raw); value.put("ok", false); } catch (Exception ignored) {}
            return value;
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        // AxisBackend owns IPC cleanup. Detaching here would break a child JVM
        // that is intentionally kept alive by AxisGameRuntimeService.
        if (webView != null) {
            webView.removeJavascriptInterface("AxisNative");
            webView.destroy();
            webView = null;
        }
        if (backend != null) backend.shutdown();
        super.onDestroy();
    }

    public final class AxisJavascriptBridge {
        @JavascriptInterface
        public String getInitialData() {
            return backend.getInitialData().toString();
        }

        @JavascriptInterface
        public void refreshVersions() {
            backend.refreshVersions();
        }

        @JavascriptInterface
        public String createInstance(String name, String version, String loader) {
            String result = backend.createInstance(name, version, loader);
            dispatch("state", backend.getInitialData());
            return result;
        }

        @JavascriptInterface
        public String selectInstance(String id) {
            String result = backend.selectInstance(id);
            dispatch("state", backend.getInitialData());
            return result;
        }

        @JavascriptInterface
        public String renameInstance(String id, String name) {
            String result = backend.renameInstance(id, name);
            dispatch("state", backend.getInitialData());
            return result;
        }

        @JavascriptInterface
        public String deleteInstance(String id) {
            String result = backend.deleteInstance(id);
            dispatch("state", backend.getInitialData());
            return result;
        }

        @JavascriptInterface
        public String cloneInstance(String id, String name) {
            String result = backend.cloneInstance(id, name);
            dispatch("state", backend.getInitialData());
            return result;
        }

        @JavascriptInterface
        public void requestInstanceExport(String id) {
            runOnUiThread(() -> MainActivity.this.requestInstanceExport(id));
        }

        @JavascriptInterface
        public void requestInstanceImport() {
            runOnUiThread(MainActivity.this::requestInstanceImport);
        }

        @JavascriptInterface
        public String saveInstanceLaunchOptions(String id, String minRam, String maxRam, String jvmArgs) {
            return backend.saveInstanceLaunchOptions(id, minRam, maxRam, jvmArgs);
        }

        @JavascriptInterface
        public String saveInstanceGraphicsOptions(String id, String fpsLimit, String renderScale, String vsync, boolean autoPerformanceEnabled) {
            return backend.saveInstanceGraphicsOptions(id, fpsLimit, renderScale, vsync, autoPerformanceEnabled);
        }

        @JavascriptInterface
        public void searchMods(String query, String gameVersion, String loader) {
            backend.searchMods(query, gameVersion, loader);
        }

        @JavascriptInterface
        public void installMod(String versionId, String instanceId) {
            backend.installMod(versionId, instanceId);
        }

        @JavascriptInterface
        public String getWorlds(String instanceId) {
            return backend.getWorlds(instanceId).toString();
        }

        @JavascriptInterface
        public String inspectWorld(String instanceId, String worldFolder) {
            return backend.inspectWorld(instanceId, worldFolder).toString();
        }

        @JavascriptInterface
        public String saveWorldBase(String instanceId, String worldFolder, String name,
                String x, String y, String z, String dimension) {
            return backend.saveWorldBase(instanceId, worldFolder, name, x, y, z, dimension).toString();
        }

        @JavascriptInterface
        public String deleteWorldBase(String instanceId, String worldFolder, String baseId) {
            return backend.deleteWorldBase(instanceId, worldFolder, baseId).toString();
        }

        @JavascriptInterface
        public String getGameInputStatus() {
            return AxisNativeEngine.getGameInputStatus().toString();
        }

        @JavascriptInterface
        public String dispatchGameInput(String type, String code, int x, int y, float value, int pointerId) {
            return AxisNativeEngine.dispatchGameInput(type, code, x, y, value, pointerId).toString();
        }

        @JavascriptInterface
        public String copyText(String text) {
            JSONObject result = new JSONObject();
            try {
                android.content.ClipboardManager manager = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (manager == null) {
                    result.put("ok", false);
                    result.put("message", "Clipboard Android tidak tersedia.");
                } else {
                    manager.setPrimaryClip(android.content.ClipData.newPlainText("IMZYY AXIS", text == null ? "" : text));
                    result.put("ok", true);
                    result.put("message", "Disalin ke clipboard.");
                }
            } catch (Exception exception) {
                try { result.put("ok", false); result.put("message", "Gagal menyalin teks."); } catch (Exception ignored) { }
            }
            return result.toString();
        }

        @JavascriptInterface
        public void requestBedrockImport(String category) {
            runOnUiThread(() -> requestBedrockImportPicker(category));
        }

        @JavascriptInterface
        public void requestJavaShaderPort() {
            runOnUiThread(MainActivity.this::requestJavaShaderPortPicker);
        }

        @JavascriptInterface
        public String getBedrockStatus() {
            return BedrockContentManager.getStatus(MainActivity.this).toString();
        }

        @JavascriptInterface
        public String launchBedrock() {
            runOnUiThread(() -> dispatch("bedrockLaunch", BedrockContentManager.launchMinecraft(MainActivity.this)));
            JSONObject queued = new JSONObject();
            try { queued.put("ok", true); queued.put("pending", true); queued.put("message", "Meminta Android membuka Minecraft Bedrock..."); } catch (Exception ignored) { }
            return queued.toString();
        }

        @JavascriptInterface
        public String installBedrockQuickActionsPack() {
            try {
                java.io.File file = BedrockQuickActionsPackGenerator.create(new java.io.File(getCacheDir(), "bedrock-export"));
                runOnUiThread(() -> dispatch("bedrockQuickPack", BedrockContentManager.openGeneratedMcpack(MainActivity.this, file)));
                JSONObject queued = new JSONObject();
                queued.put("ok", true); queued.put("pending", true); queued.put("message", "Quick Actions pack dibuat; membuka Minecraft untuk impor...");
                return queued.toString();
            } catch (Exception exception) {
                JSONObject failure = new JSONObject();
                try { failure.put("ok", false); failure.put("message", "Gagal membuat quick-actions pack: " + exception.getMessage()); } catch (Exception ignored) { }
                return failure.toString();
            }
        }

        @JavascriptInterface
        public String createBedrockShaderTemplate() {
            try {
                java.io.File file = BedrockShaderTemplateConverter.createStarterTemplate(new java.io.File(getCacheDir(), "bedrock-export"));
                runOnUiThread(() -> dispatch("bedrockShaderPort", BedrockContentManager.openGeneratedMcpack(MainActivity.this, file)));
                JSONObject queued = new JSONObject();
                queued.put("ok", true); queued.put("pending", true); queued.put("message", "Starter template dibuat; membuka Minecraft untuk impor...");
                return queued.toString();
            } catch (Exception exception) {
                JSONObject failure = new JSONObject();
                try { failure.put("ok", false); failure.put("message", "Gagal membuat template: " + exception.getMessage()); } catch (Exception ignored) { }
                return failure.toString();
            }
        }

        @JavascriptInterface
        public String getInstanceAssets(String instanceId) {
            return backend.getInstanceAssets(instanceId).toString();
        }

        @JavascriptInterface
        public void requestModPackageImport(String instanceId) {
            runOnUiThread(() -> requestModPackagePicker(instanceId));
        }

        @JavascriptInterface
        public void requestMrpackImport(String instanceId) {
            runOnUiThread(() -> requestMrpackPicker(instanceId));
        }

        @JavascriptInterface
        public void requestResourcePackImport(String instanceId) {
            runOnUiThread(() -> requestResourcePackPicker(instanceId));
        }

        @JavascriptInterface
        public void requestShaderPackImport(String instanceId) {
            runOnUiThread(() -> requestShaderPackPicker(instanceId));
        }

        @JavascriptInterface
        public void requestControlLayoutImport(String instanceId) {
            runOnUiThread(() -> requestControlLayoutPicker(instanceId));
        }

        @JavascriptInterface
        public void searchShaders(String query, String instanceId) {
            backend.searchShaders(query, instanceId);
        }

        @JavascriptInterface
        public void installShader(String versionId, String instanceId) {
            backend.installShader(versionId, instanceId);
        }

        @JavascriptInterface
        public String setShaderOptimization(String instanceId, boolean enabled) {
            return backend.setShaderOptimization(instanceId, enabled);
        }

        @JavascriptInterface
        public String removeInstanceAsset(String instanceId, String type, String name) {
            return backend.removeInstanceAsset(instanceId, type, name);
        }

        @JavascriptInterface
        public void requestSkinImport() {
            runOnUiThread(MainActivity.this::requestSkinPicker);
        }

        @JavascriptInterface
        public String getSkinPreview(String fileName) {
            return backend.getSkinPreview(fileName);
        }

        @JavascriptInterface
        public String registerGuest(String username, String password) {
            return backend.registerGuest(username, password);
        }

        @JavascriptInterface
        public String loginGuest(String username, String password) {
            return backend.loginGuest(username, password);
        }

        @JavascriptInterface
        public String logoutGuest() {
            return backend.logoutGuest();
        }
        @JavascriptInterface
        public String startMicrosoftLogin() {
            return backend.startMicrosoftLogin();
        }

        @JavascriptInterface
        public String logoutMicrosoft() {
            String result = backend.logoutMicrosoft();
            dispatch("state", backend.getInitialData());
            return result;
        }

        @JavascriptInterface
        public void openMicrosoftVerification() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://microsoft.com/devicelogin")));
                } catch (ActivityNotFoundException exception) {
                    Toast.makeText(MainActivity.this, "Browser tidak tersedia untuk membuka Microsoft login.", Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void openEglSurfaceTest(String rendererId) {
            runOnUiThread(() -> {
                Intent intent = new Intent(MainActivity.this, AxisGameSurfaceActivity.class);
                intent.putExtra(AxisGameSurfaceActivity.EXTRA_RENDERER_ID, rendererId);
                startActivity(intent);
            });
        }

        @JavascriptInterface
        public void requestRuntimeImport() {
            runOnUiThread(MainActivity.this::requestRuntimePicker);
        }

        @JavascriptInterface
        public void downloadRecommendedJava21() {
            backend.downloadRecommendedJava21();
        }

        @JavascriptInterface
        public void requestLwjglNativeBundleImport() {
            runOnUiThread(MainActivity.this::requestLwjglNativeBundlePicker);
        }

        @JavascriptInterface
        public void estimateMinecraftInstall(String instanceId, String versionId) {
            backend.estimateMinecraftInstall(instanceId, versionId);
        }

        @JavascriptInterface
        public void cancelMinecraftInstallEstimate(String instanceId, String versionId) {
            backend.cancelMinecraftInstallEstimate(instanceId, versionId);
        }

        @JavascriptInterface
        public void installMinecraftVersion(String instanceId, String versionId) {
            backend.installMinecraftVersion(instanceId, versionId);
        }

        @JavascriptInterface
        public void prepareLibrary(String instanceId, String source, String versionOverride) {
            backend.prepareLibrary(instanceId, source, versionOverride);
        }

        @JavascriptInterface
        public String setRendererPreference(String instanceId, String renderer) {
            String result = backend.setRendererPreference(instanceId, renderer);
            dispatch("state", backend.getInitialData());
            return result;
        }

        @JavascriptInterface
        public void requestCurseForgeImport(String instanceId) {
            runOnUiThread(() -> requestCurseForgePicker(instanceId));
        }

        @JavascriptInterface
        public void requestOptiFineImport(String instanceId) {
            runOnUiThread(() -> requestOptiFinePicker(instanceId));
        }

        @JavascriptInterface
        public String addServer(String name, String host, String port) {
            String result = backend.addServer(name, host, port);
            dispatch("state", backend.getInitialData());
            return result;
        }

        @JavascriptInterface
        public String removeServer(String id) {
            String result = backend.removeServer(id);
            dispatch("state", backend.getInitialData());
            return result;
        }

        @JavascriptInterface
        public void testServerConnection(String id) {
            backend.testServerConnection(id);
        }

        @JavascriptInterface
        public String setInviteRelayUrl(String url) {
            return backend.setInviteRelayUrl(url);
        }

        @JavascriptInterface
        public void startLanInviteHost(String port) {
            backend.startLanInviteHost(port);
        }

        @JavascriptInterface
        public void joinLanInvite(String code) {
            backend.joinLanInvite(code);
        }

        @JavascriptInterface
        public void startOnlineInviteHost(String port) {
            backend.startOnlineInviteHost(port);
        }

        @JavascriptInterface
        public void joinOnlineInvite(String code, String username) {
            backend.joinOnlineInvite(code, username);
        }

        @JavascriptInterface
        public void stopInviteSession() {
            backend.stopInviteSession();
        }

        @JavascriptInterface
        public String setProfileName(String name) {
            String result = backend.setProfileName(name);
            dispatch("state", backend.getInitialData());
            return result;
        }

        @JavascriptInterface
        public String setPerformancePreset(String preset) {
            String result = backend.setPerformancePreset(preset);
            dispatch("state", backend.getInitialData());
            return result;
        }

        @JavascriptInterface
        public String clearCache() {
            String result = backend.clearCache();
            dispatch("state", backend.getInitialData());
            return result;
        }

        @JavascriptInterface
        public String testRuntimeHost(String runtimeId) {
            return backend.testRuntimeHost(runtimeId);
        }

        @JavascriptInterface
        public String launchMinecraft() {
            requestGameNotificationPermission();
            return backend.launchMinecraft();
        }

        @JavascriptInterface
        public String launchMinecraftToServer(String serverAddress) {
            requestGameNotificationPermission();
            return backend.launchMinecraftToServer(serverAddress);
        }

        @JavascriptInterface
        public String stopMinecraft() {
            return backend.stopMinecraft();
        }

        @JavascriptInterface
        public String copyDiagnostics() {
            String value = backend.copyDiagnostics();
            android.content.ClipboardManager manager = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (manager != null) manager.setPrimaryClip(android.content.ClipData.newPlainText("AXIS Launcher Diagnostics", value));
            return "Diagnostik disalin ke clipboard.";
        }
    }
}
