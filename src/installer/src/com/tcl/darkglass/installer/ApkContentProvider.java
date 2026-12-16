package com.tcl.darkglass.installer;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

public class ApkContentProvider extends ContentProvider {

    public static final String AUTHORITY = "com.tcl.darkglass.installer.apks";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (uri == null || getContext() == null) throw new FileNotFoundException("Null URI");
        String name = uri.getLastPathSegment();
        if (!"launcher.apk".equals(name) && !"browser.apk".equals(name)) {
            throw new FileNotFoundException("Disallowed file: " + name);
        }
        File file = new File(getContext().getCacheDir(), name);
        if (!file.exists()) throw new FileNotFoundException("Missing file: " + file.getAbsolutePath());
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] sa, String so) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] sa) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] sa) { return 0; }
}
