package id.restaurantcontoh.pos;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.Manifest;
import android.os.Bundle;
import android.os.Build;
import android.os.Message;
import android.net.Uri;
import android.webkit.WebView;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebViewClient;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.widget.FrameLayout;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;
import android.print.PrintManager;
import android.print.PrintDocumentAdapter;
import android.print.PrintAttributes;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.InputStream;
import java.util.Set;
import java.util.UUID;

import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {

    private WebView webView;
    private WebView printWebView;
    private FrameLayout webViewContainer;

    private ValueCallback<Uri[]> filePathCallback;

    private static final int FILE_CHOOSER_REQUEST_CODE = 101;
    private static final int BACKUP_REQUEST_CODE = 102;
    private static final int RESTORE_REQUEST_CODE = 103;
    private static final int REQUEST_BLUETOOTH = 100;

    private BluetoothAdapter bluetoothAdapter;
    
    private BluetoothSocket bluetoothSocket;
    private OutputStream outputStream;
    
    private BluetoothSocket captainBluetoothSocket;
    private OutputStream captainOutputStream;

    private String backupJson = "";

    private static final UUID PRINTER_UUID =
        UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");


   
    // =====================================
    // PDF BRIDGE
    // =====================================

    
public class PdfBridge {

    @JavascriptInterface
    public void saveAsPdf(String title, String html) {

        runOnUiThread(() -> {

            WebView pdfWebView = null;

            try {

                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.KITKAT) {
                    throw new Exception(
                        "PDF requires Android 4.4 or newer."
                    );
                }

                if (html == null || html.trim().isEmpty()) {
                    throw new Exception(
                        "Report content is empty."
                    );
                }

                PrintManager printManager =
                    (PrintManager) getSystemService(
                        Context.PRINT_SERVICE
                    );

                if (printManager == null) {
                    throw new Exception(
                        "Print service is unavailable."
                    );
                }

                String documentTitle =
                    (title == null || title.trim().isEmpty())
                    ? "Sales Report"
                    : title.trim();

                pdfWebView = new WebView(MainActivity.this);

                WebSettings pdfSettings =
                    pdfWebView.getSettings();

                // Report HTML is static; JavaScript is not needed.
                pdfSettings.setJavaScriptEnabled(false);
                pdfSettings.setDomStorageEnabled(false);
                pdfSettings.setAllowFileAccess(true);

                WebView finalPdfWebView = pdfWebView;

                pdfWebView.setWebViewClient(new WebViewClient() {

                    private boolean printStarted = false;

                    @Override
                    public void onPageFinished(
                            WebView view,
                            String url) {

                        if (printStarted) return;
                        printStarted = true;

                        try {

                            PrintDocumentAdapter originalAdapter =
                                view.createPrintDocumentAdapter(
                                    documentTitle
                                );

                            PrintDocumentAdapter managedAdapter =
                                new PrintDocumentAdapter() {

                                    @Override
                                    public void onLayout(
                                            PrintAttributes oldAttributes,
                                            PrintAttributes newAttributes,
                                            android.os.CancellationSignal cancellationSignal,
                                            LayoutResultCallback callback,
                                            android.os.Bundle extras) {

                                        originalAdapter.onLayout(
                                            oldAttributes,
                                            newAttributes,
                                            cancellationSignal,
                                            callback,
                                            extras
                                        );
                                    }

                                    @Override
                                    public void onWrite(
                                            android.print.PageRange[] pages,
                                            android.os.ParcelFileDescriptor destination,
                                            android.os.CancellationSignal cancellationSignal,
                                            WriteResultCallback callback) {

                                        originalAdapter.onWrite(
                                            pages,
                                            destination,
                                            cancellationSignal,
                                            callback
                                        );
                                    }

                                    @Override
                                    public void onFinish() {

                                        try {
                                            originalAdapter.onFinish();
                                        } finally {
                                            finalPdfWebView.stopLoading();
                                            finalPdfWebView.destroy();
                                        }
                                    }
                                };

                            PrintAttributes attributes =
                                new PrintAttributes.Builder()
                                    .setMediaSize(
                                        PrintAttributes.MediaSize.ISO_A4
                                    )
                                    .setColorMode(
                                        PrintAttributes.COLOR_MODE_COLOR
                                    )
                                    .setMinMargins(
                                        new PrintAttributes.Margins(
                                            250, 250, 250, 250
                                        )
                                    )
                                    .build();

                            printManager.print(
                                documentTitle,
                                managedAdapter,
                                attributes
                            );

                        } catch (Exception e) {

                            finalPdfWebView.stopLoading();
                            finalPdfWebView.destroy();

                            android.widget.Toast.makeText(
                                MainActivity.this,
                                "PDF error: " + e.getMessage(),
                                android.widget.Toast.LENGTH_LONG
                            ).show();
                        }
                    }
                });

                pdfWebView.loadDataWithBaseURL(
                    "file:///android_asset/",
                    html,
                    "text/html",
                    "UTF-8",
                    null
                );

            } catch (Exception e) {

                if (pdfWebView != null) {
                    pdfWebView.stopLoading();
                    pdfWebView.destroy();
                }

                android.widget.Toast.makeText(
                    MainActivity.this,
                    "PDF error: " + e.getMessage(),
                    android.widget.Toast.LENGTH_LONG
                ).show();
            }
        });
    }
}



    // =====================================
    // ON CREATE
    // =====================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();

        webView = new WebView(this);

        webViewContainer = new FrameLayout(this);

        webViewContainer.addView(
            webView,
            new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        );

        setContentView(webViewContainer);


        // MAIN WEBVIEW SETTINGS

        WebSettings settings = webView.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(true);


        // JAVASCRIPT BRIDGES

        webView.addJavascriptInterface(
            new PrinterBridge(),
            "AndroidPrinter"
        );

        webView.addJavascriptInterface(
    new PdfBridge(),
    "AndroidPDF"
);

webView.addJavascriptInterface(
    new BackupBridge(),
    "Android"
);

        webView.addJavascriptInterface(
            new RestoreBridge(),
            "AndroidRestore"
        );


        webView.setWebViewClient(new WebViewClient());


        // =====================================
        // WEB CHROME CLIENT
        // =====================================

        webView.setWebChromeClient(new WebChromeClient() {

            @Override
            public boolean onShowFileChooser(
                    WebView webView,
                    ValueCallback<Uri[]> filePathCallback,
                    FileChooserParams fileChooserParams) {

                if (MainActivity.this.filePathCallback != null) {
                    MainActivity.this.filePathCallback
                        .onReceiveValue(null);
                }

                MainActivity.this.filePathCallback =
                    filePathCallback;

                try {

                    Intent intent =
                        fileChooserParams.createIntent();

                    startActivityForResult(
                        intent,
                        FILE_CHOOSER_REQUEST_CODE
                    );

                    return true;

                } catch (Exception e) {

                    MainActivity.this.filePathCallback = null;

                    return false;
                }
            }


            // =====================================
            // REPORT POPUP WEBVIEW
            // =====================================

@Override
public boolean onCreateWindow(
        WebView view,
        boolean isDialog,
        boolean isUserGesture,
        Message resultMsg) {

    if (webViewContainer == null || resultMsg == null) {
        return false;
    }

    // Tutup jendela laporan sebelumnya
    if (printWebView != null) {

        printWebView.stopLoading();
        webViewContainer.removeView(printWebView);
        printWebView.destroy();
        printWebView = null;
    }

    WebView reportView = null;

    try {

        reportView = new WebView(MainActivity.this);
        printWebView = reportView;

        WebSettings printSettings = reportView.getSettings();

        printSettings.setJavaScriptEnabled(true);
        printSettings.setDomStorageEnabled(true);
        printSettings.setAllowFileAccess(true);
        printSettings.setJavaScriptCanOpenWindowsAutomatically(true);
        printSettings.setSupportMultipleWindows(true);

        reportView.addJavascriptInterface(
            new PdfBridge(),
            "AndroidPDF"
        );

        reportView.setWebViewClient(new WebViewClient());

        reportView.setWebChromeClient(new WebChromeClient() {

            @Override
            public void onCloseWindow(WebView window) {

                window.stopLoading();

                if (webViewContainer != null) {
                    webViewContainer.removeView(window);
                }

                window.destroy();

                if (printWebView == window) {
                    printWebView = null;
                }
            }
        });

        webViewContainer.addView(
            reportView,
            new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        );

        WebView.WebViewTransport transport =
            (WebView.WebViewTransport) resultMsg.obj;

        if (transport == null) {
            throw new Exception("Report window transport unavailable.");
        }

        transport.setWebView(reportView);
        resultMsg.sendToTarget();

        return true;

    } catch (Exception e) {

        if (reportView != null) {

            if (webViewContainer != null) {
                webViewContainer.removeView(reportView);
            }

            reportView.stopLoading();
            reportView.destroy();
        }

        printWebView = null;

        android.widget.Toast.makeText(
            MainActivity.this,
            "Report window error: " + e.getMessage(),
            android.widget.Toast.LENGTH_LONG
        ).show();

        return false;
    }
}
          
        });


        // LOAD POS

        webView.loadUrl(
            "file:///android_asset/index.html"
        );

        requestBluetoothPermission();
    }


    // =====================================
    // BLUETOOTH PERMISSION
    // =====================================

    private void requestBluetoothPermission() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {

            if (checkSelfPermission(
                    Manifest.permission.BLUETOOTH_CONNECT
                ) != PackageManager.PERMISSION_GRANTED) {

                requestPermissions(
                    new String[]{
                        Manifest.permission.BLUETOOTH_CONNECT,
                        Manifest.permission.BLUETOOTH_SCAN
                    },
                    REQUEST_BLUETOOTH
                );
            }
        }
    }


    private boolean hasBluetoothPermission() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {

            return checkSelfPermission(
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED;
        }

        return true;
    }


    // =====================================
    // BLUETOOTH PRINTER BRIDGE
    // =====================================

    public class PrinterBridge {

        @JavascriptInterface
        public String getPairedPrinters() {

            try {

                if (bluetoothAdapter == null) {
                    return "ERROR: Bluetooth is not supported.";
                }

                if (!hasBluetoothPermission()) {
                    return "ERROR: Bluetooth permission not granted.";
                }

                Set<BluetoothDevice> devices =
                    bluetoothAdapter.getBondedDevices();

                JSONArray list = new JSONArray();

                for (BluetoothDevice device : devices) {

                    JSONObject item = new JSONObject();

                    item.put("name", device.getName());
                    item.put("address", device.getAddress());

                    list.put(item);
                }

                return list.toString();

            } catch (Exception e) {

                return "ERROR: " + e.getMessage();
            }
        }


      
@JavascriptInterface
public String connect(String address) {

    try {

        if (bluetoothAdapter == null) {
            return "ERROR: Bluetooth is not supported.";
        }

        if (!hasBluetoothPermission()) {
            return "ERROR: Bluetooth permission not granted.";
        }

        if (address == null || address.trim().isEmpty()) {
            return "ERROR: Printer address is empty.";
        }

        // Tutup koneksi printer sebelumnya
        closePrinter();

        BluetoothDevice device =
            bluetoothAdapter.getRemoteDevice(address.trim());

        bluetoothSocket =
            device.createRfcommSocketToServiceRecord(
                PRINTER_UUID
            );

        bluetoothSocket.connect();

        outputStream = bluetoothSocket.getOutputStream();

        return "CONNECTED";

    } catch (Exception e) {

        closePrinter();

        return "ERROR: " + e.getMessage();
    }
}

        @JavascriptInterface
public String connectCaptain(String address) {

    try {

        if (bluetoothAdapter == null) {
            return "ERROR: Bluetooth is not supported.";
        }

        if (!hasBluetoothPermission()) {
            return "ERROR: Bluetooth permission not granted.";
        }

        if (captainBluetoothSocket != null) {
            closeCaptainPrinter();
        }

        BluetoothDevice device =
            bluetoothAdapter.getRemoteDevice(address);

        captainBluetoothSocket =
            device.createRfcommSocketToServiceRecord(
                PRINTER_UUID
            );

        captainBluetoothSocket.connect();

        captainOutputStream =
            captainBluetoothSocket.getOutputStream();

        return "CONNECTED";

    } catch (Exception e) {

        closeCaptainPrinter();

        return "ERROR: " + e.getMessage();
    }
}
@JavascriptInterface
public String printCaptain(String data) {

    try {

        if (captainOutputStream == null ||
    captainBluetoothSocket == null ||
    !captainBluetoothSocket.isConnected()) {

    return "ERROR: Captain Order printer is not connected.";
}

        captainOutputStream.write(
            data.getBytes("UTF-8")
        );

        captainOutputStream.flush();

        return "PRINTED";

    } catch (Exception e) {

        return "ERROR: " + e.getMessage();
    }
}

@JavascriptInterface
public void disconnectCaptain() {
    closeCaptainPrinter();
}

        @JavascriptInterface
        public String print(String data) {

            try {

                if (outputStream == null ||
                    bluetoothSocket == null ||
                    !bluetoothSocket.isConnected()) {

                    return "ERROR: Printer is not connected.";
                }

                outputStream.write(data.getBytes("UTF-8"));
                outputStream.flush();

                return "PRINTED";

            } catch (Exception e) {

                return "ERROR: " + e.getMessage();
            }
        }


        // =====================================
        // PRINT LOGO
        // =====================================

        @JavascriptInterface
        public String printLogo(
                String imageData,
                int paperWidth) {

            try {

                if (outputStream == null ||
                    bluetoothSocket == null ||
                    !bluetoothSocket.isConnected()) {

                    return "ERROR: Printer is not connected.";
                }

                String base64 = imageData;

                if (base64.contains(",")) {

                    base64 = base64.substring(
                        base64.indexOf(",") + 1
                    );
                }

                byte[] imageBytes = Base64.decode(
                    base64,
                    Base64.DEFAULT
                );

                Bitmap bitmap = BitmapFactory.decodeByteArray(
                    imageBytes,
                    0,
                    imageBytes.length
                );

                if (bitmap == null) {
                    return "ERROR: Invalid logo image.";
                }

                int maxWidth =
                    paperWidth == 58 ? 384 : 576;

                int height = Math.max(
                    1,
                    bitmap.getHeight() * maxWidth /
                    bitmap.getWidth()
                );

                Bitmap resized = Bitmap.createScaledBitmap(
                    bitmap,
                    maxWidth,
                    height,
                    true
                );

                int widthBytes = (maxWidth + 7) / 8;


                outputStream.write(
                    new byte[]{
                        0x1B, 0x61, 0x01
                    }
                );


                outputStream.write(
                    new byte[]{
                        0x1D, 0x76, 0x30, 0x00,
                        (byte)(widthBytes & 0xFF),
                        (byte)((widthBytes >> 8) & 0xFF),
                        (byte)(height & 0xFF),
                        (byte)((height >> 8) & 0xFF)
                    }
                );


                for (int y = 0; y < height; y++) {

                    for (int xByte = 0;
                         xByte < widthBytes;
                         xByte++) {

                        int value = 0;

                        for (int bit = 0; bit < 8; bit++) {

                            int x = xByte * 8 + bit;

                            if (x < maxWidth) {

                                int pixel =
                                    resized.getPixel(x, y);

                                int alpha =
                                    (pixel >> 24) & 0xFF;

                                int red =
                                    (pixel >> 16) & 0xFF;

                                int green =
                                    (pixel >> 8) & 0xFF;

                                int blue =
                                    pixel & 0xFF;

                                int gray =
                                    (red * 299 +
                                     green * 587 +
                                     blue * 114) / 1000;

                                if (alpha >= 128 && gray < 160) {

                                    value |= (0x80 >> bit);
                                }
                            }
                        }

                        outputStream.write(value);
                    }
                }


                outputStream.write(
                    new byte[]{0x0A, 0x0A}
                );

                outputStream.flush();

                resized.recycle();
                bitmap.recycle();

                return "PRINTED";

            } catch (Exception e) {

                return "ERROR: " + e.getMessage();
            }
        }


        @JavascriptInterface
        public void disconnect() {
            closePrinter();
        }
    }


    // =====================================
    // BACKUP BRIDGE
    // =====================================

    public class BackupBridge {

        @JavascriptInterface
        public void backupData(String json) {

            runOnUiThread(() -> {

                Intent intent =
                    new Intent(Intent.ACTION_CREATE_DOCUMENT);

                intent.addCategory(
                    Intent.CATEGORY_OPENABLE
                );

                intent.setType("application/json");

                intent.putExtra(
                    Intent.EXTRA_TITLE,
                    "Restaurant-Contoh-Backup.json"
                );

                backupJson = json;

                startActivityForResult(
                    intent,
                    BACKUP_REQUEST_CODE
                );
            });
        }
    }


    // =====================================
    // RESTORE BRIDGE
    // =====================================

    public class RestoreBridge {

        @JavascriptInterface
        public void openRestorePicker() {

            runOnUiThread(() -> {

                Intent intent =
                    new Intent(Intent.ACTION_OPEN_DOCUMENT);

                intent.addCategory(
                    Intent.CATEGORY_OPENABLE
                );

                intent.setType("application/json");

                startActivityForResult(
                    intent,
                    RESTORE_REQUEST_CODE
                );
            });
        }
    }


    // =====================================
    // CLOSE BLUETOOTH PRINTER
    // =====================================

    private void closePrinter() {

        try {

            if (outputStream != null) {
                outputStream.close();
            }

        } catch (Exception ignored) {}


        try {

            if (bluetoothSocket != null) {
                bluetoothSocket.close();
            }

        } catch (Exception ignored) {}


        outputStream = null;
        bluetoothSocket = null;
    }
private void closeCaptainPrinter() {

    try {
        if (captainOutputStream != null) {
            captainOutputStream.close();
            captainOutputStream = null;
        }

        if (captainBluetoothSocket != null) {
            captainBluetoothSocket.close();
            captainBluetoothSocket = null;
        }

    } catch (Exception e) {
        e.printStackTrace();
    }
}

    // =====================================
    // ACTIVITY RESULT
    // =====================================

    
@Override
protected void onActivityResult(
        int requestCode,
        int resultCode,
        Intent data) {

    super.onActivityResult(
        requestCode,
        resultCode,
        data
    );

    // BACKUP
    if (requestCode == BACKUP_REQUEST_CODE) {

        try {
            if (resultCode == RESULT_OK &&
                data != null &&
                data.getData() != null) {

                if (backupJson == null || backupJson.trim().isEmpty()) {
                    throw new java.io.IOException(
                        "Backup data is empty."
                    );
                }

                try (OutputStream stream =
                    getContentResolver().openOutputStream(
                        data.getData()
                    )) {

                    if (stream == null) {
                        throw new java.io.IOException(
                            "Cannot open backup file."
                        );
                    }

                    stream.write(backupJson.getBytes("UTF-8"));
                    stream.flush();
                }

                android.widget.Toast.makeText(
                    MainActivity.this,
                    "Backup saved successfully!",
                    android.widget.Toast.LENGTH_LONG
                ).show();
            }

        } catch (Exception e) {

            android.widget.Toast.makeText(
                MainActivity.this,
                "Backup failed: " + e.getMessage(),
                android.widget.Toast.LENGTH_LONG
            ).show();

        } finally {
            backupJson = "";
        }

        return;
    }


    // RESTORE
    if (requestCode == RESTORE_REQUEST_CODE) {

        if (resultCode == RESULT_OK &&
            data != null &&
            data.getData() != null) {

            try (
                InputStream inputStream =
                    getContentResolver().openInputStream(
                        data.getData()
                    );

                ByteArrayOutputStream buffer =
                    new ByteArrayOutputStream()
            ) {

                if (inputStream == null) {
                    throw new java.io.IOException(
                        "Cannot open selected backup file."
                    );
                }

                byte[] bytes = new byte[4096];
                int length;

                while ((length = inputStream.read(bytes)) != -1) {
                    buffer.write(bytes, 0, length);
                }

                String json = buffer.toString("UTF-8");

                if (json.trim().isEmpty()) {
                    throw new java.io.IOException(
                        "Selected backup file is empty."
                    );
                }

                webView.evaluateJavascript(
                    "handleRestoreJson(" +
                    JSONObject.quote(json) +
                    ");",
                    null
                );

            } catch (Exception e) {

                android.widget.Toast.makeText(
                    MainActivity.this,
                    "Restore failed: " + e.getMessage(),
                    android.widget.Toast.LENGTH_LONG
                ).show();
            }
        }

        return;
    }


    // FILE CHOOSER
    if (requestCode == FILE_CHOOSER_REQUEST_CODE) {

        if (filePathCallback != null) {

            Uri[] results = null;

            if (resultCode == RESULT_OK &&
                data != null) {

                Uri selectedUri = data.getData();

                if (selectedUri != null) {
                    results = new Uri[]{selectedUri};
                }
            }

            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        }
    }
}

    // =====================================
    // ON DESTROY
    // =====================================

   
@Override
protected void onDestroy() {

    closePrinter();
    closeCaptainPrinter();

    // Tutup file chooser jika masih aktif
    if (filePathCallback != null) {
        filePathCallback.onReceiveValue(null);
        filePathCallback = null;
    }

    // Bersihkan WebView laporan
    if (printWebView != null) {
        printWebView.stopLoading();
        printWebView.destroy();
        printWebView = null;
    }

    // Bersihkan WebView utama
    if (webView != null) {
        webView.stopLoading();

        if (webViewContainer != null) {
            webViewContainer.removeView(webView);
        }

        webView.destroy();
        webView = null;
    }

    if (webViewContainer != null) {
        webViewContainer.removeAllViews();
        webViewContainer = null;
    }

    backupJson = "";

    super.onDestroy();
} 

    // =====================================
    // BACK BUTTON
    // =====================================

@Override
public void onBackPressed() {

    // Tutup jendela laporan jika masih terbuka
    if (printWebView != null) {

        printWebView.stopLoading();

        if (webViewContainer != null) {
            webViewContainer.removeView(printWebView);
        }

        printWebView.destroy();
        printWebView = null;

        return;
    }

    // Kembali ke halaman sebelumnya
    if (webView != null && webView.canGoBack()) {
        webView.goBack();
        return;
    }

    // Tetap di aplikasi jika tidak ada halaman sebelumnya
}
    
}

