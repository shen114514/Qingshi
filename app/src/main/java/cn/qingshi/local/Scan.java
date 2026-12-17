package cn.qingshi.local;

import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import android.graphics.*;
import android.net.*;
import android.provider.*;
import android.util.Size;
import com.googlecode.tesseract.android.TessBaseAPI;
import java.io.*;
import java.security.*;
import java.util.*;

class Item extends Study {
  Uri uri;
  String name, path, key, hash = "";
  long bytes, time;
  boolean video, star, shot, chat, dup, similar;
  int group;
}

class Scan {
  final Context ctx;
  final ContentResolver cr;
  volatile boolean stop, pause;
  int errors, ocrErrors, hits;
  SQLiteDatabase db;
  TessBaseAPI tess;
  boolean unavailable;

  interface Progress {
    void report(String msg);
  }

  Progress progress;

  Scan(Context c, Progress p) {
    ctx = c;
    cr = c.getContentResolver();
    progress = p;
  }

  void check() throws InterruptedException {
    while (pause && !stop) Thread.sleep(150);
    if (stop) throw new InterruptedException();
  }

  static Bitmap decode(ContentResolver cr, Uri u, int max) throws IOException {
    return ImageDecoder.decodeBitmap(
        ImageDecoder.createSource(cr, u),
        (d, info, src) -> {
          Size size = info.getSize();
          double scale = Math.min(1.0, max / (double) Math.max(size.getWidth(), size.getHeight()));
          d.setTargetSize(
              Math.max(1, (int) (size.getWidth() * scale)),
              Math.max(1, (int) (size.getHeight() * scale)));
          d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
          d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
        });
  }

  void analyze(Item x, boolean deep) throws Exception {
    Bitmap b = decode(cr, x.uri, 320), small = Bitmap.createScaledBitmap(b, 160, 160, true);
    int[] p = new int[25600];
    small.getPixels(p, 0, 160, 0, 0, 160, 160);
    small.recycle();
    if (b != small) b.recycle();
    x.visual(p);
    if (deep && (x.candidate || x.shot)) {
      check();
      if (unavailable) {
        ocrErrors++;
        return;
      }
      try {
        if (tess == null) {
          File dir = new File(ctx.getFilesDir(), "tessdata");
          dir.mkdirs();
          File model = new File(dir, "chi_sim.traineddata");
          if (model.length() != 2469156)
            try (InputStream in = ctx.getAssets().open(model.getName());
                OutputStream out = new FileOutputStream(model)) {
              byte[] buf = new byte[65536];
              int n;
              while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
          tess = new TessBaseAPI();
          if (!tess.init(ctx.getFilesDir().getAbsolutePath() + "/", "chi_sim")) {
            unavailable = true;
            ocrErrors++;
            return;
          }
          tess.setPageSegMode(11);
        }
        Bitmap src = decode(cr, x.uri, 1152);
        try {
          tess.setImage(src);
          String t = tess.getUTF8Text();
          if (t != null) x.read(t, x.shot);
        } finally {
          tess.clear();
          src.recycle();
        }
      } catch (LinkageError | Exception e) {
        ocrErrors++;
        if (tess == null || e instanceof LinkageError) unavailable = true;
      }
    }
  }

  String digest(Item x) throws Exception {
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    long read = 0;
    try (InputStream in = cr.openInputStream(x.uri)) {
      byte[] buf = new byte[131072];
      int n;
      while ((n = in.read(buf)) > 0) {
        check();
        md.update(buf, 0, n);
        read += n;
      }
    }
    if (read != x.bytes) throw new IOException();
    return android.util.Base64.encodeToString(md.digest(), 2);
  }

  static final String[] cols = {
    "_id",
    "_display_name",
    "relative_path",
    "_size",
    "date_modified",
    "datetaken",
    "is_favorite",
    "generation_modified",
    "volume_name"
  };

  static Item item(Cursor c, boolean v) {
    Item x = new Item();
    x.video = v;
    String volume = c.getString(8);
    x.uri =
        ContentUris.withAppendedId(
            v
                ? MediaStore.Video.Media.getContentUri(volume)
                : MediaStore.Images.Media.getContentUri(volume),
            c.getLong(0));
    x.name = c.getString(1);
    x.path = Objects.toString(c.getString(2), "");
    x.bytes = c.getLong(3);
    x.time = c.getLong(5);
    if (x.time <= 0) x.time = c.getLong(4) * 1000;
    x.star = c.getInt(6) != 0;
    x.key = x.uri + "_" + x.bytes + "_" + c.getLong(4) + "_" + c.getLong(7);
    String s = (x.path + x.name).toLowerCase(Locale.ROOT);
    x.shot = s.contains("screenshot") || s.contains("截屏") || s.contains("截图");
    x.chat =
        s.contains("wechat")
            || s.contains("weixin")
            || s.contains("tencent")
            || s.contains("qq")
            || s.contains("微信")
            || s.contains("micromsg");
    return x;
  }

  boolean unchanged(Item x) {
    try (Cursor c = cr.query(x.uri, cols, null, null, null)) {
      if (c != null && c.moveToFirst()) {
        Item y = item(c, x.video);
        return !y.star && x.key.equals(y.key);
      }
    } catch (Exception ignored) {
    }
    return false;
  }

  ArrayList<Item> run(boolean images, boolean videos, boolean deep) throws Exception {
    ArrayList<Item> out = new ArrayList<>();
    HashMap<Long, Integer> sizes = new HashMap<>();
    progress.report("正在建立媒体索引");
    for (boolean v : new boolean[] {false, true}) {
      if (v ? !videos : !images) continue;
      try (Cursor c =
          cr.query(
              v
                  ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                  : MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
              cols,
              "_size>0 AND is_pending=0 AND is_trashed=0",
              null,
              "date_added DESC")) {
        while (c != null && c.moveToNext()) {
          check();
          Item x = item(c, v);
          out.add(x);
          sizes.merge(x.bytes, 1, Integer::sum);
        }
      }
    }
    db = ctx.openOrCreateDatabase("index.db", 0, null);
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS results(k TEXT PRIMARY KEY,t INTEGER,w TEXT,s TEXT,g INTEGER,b"
            + " INTEGER,f INTEGER,h TEXT)");
    Map<String, Item> hashes = new HashMap<>();
    Map<Integer, ArrayDeque<Item>> near = new HashMap<>();
    int group = 0;
    try {
      int i = 0;
      long last = 0;
      for (Item x : out) {
        check();
        i++;
        if (System.currentTimeMillis() - last > 200) {
          last = System.currentTimeMillis();
          progress.report(
              (deep ? "文字与图像" : "图像特征") + "   " + i + " / " + out.size() + "   ·   命中缓存 " + hits);
        }
        String k = "v1" + deep + x.key;
        boolean found = false;
        int before = ocrErrors;
        try (Cursor c = db.rawQuery("SELECT * FROM results WHERE k=?", new String[] {k})) {
          if (c.moveToFirst()) {
            found = true;
            hits++;
            x.kind = c.getInt(1);
            x.why = c.getString(2);
            x.subject = c.getString(3);
            x.guard = c.getInt(4) > 0;
            x.soft = c.getInt(5) > 0;
            x.finger = c.getLong(6);
            x.hash = c.getString(7);
          }
        }
        try {
          if (!found && !x.video) analyze(x, deep);
          boolean need = sizes.get(x.bytes) > 1 && x.hash.isEmpty();
          if (need) x.hash = digest(x);
          if ((!found || need) && ocrErrors == before)
            db.execSQL(
                "INSERT OR REPLACE INTO results VALUES(?,?,?,?,?,?,?,?)",
                new Object[] {
                  k, x.kind, x.why, x.subject, x.guard ? 1 : 0, x.soft ? 1 : 0, x.finger, x.hash
                });
        } catch (InterruptedException e) {
          throw e;
        } catch (Exception e) {
          errors++;
          continue;
        }
        if (!x.hash.isEmpty()) {
          Item prev = hashes.putIfAbsent(x.hash, x);
          if (prev != null) {
            prev.dup = x.dup = true;
            if (prev.group == 0) prev.group = ++group;
            x.group = prev.group;
          }
        }
        if (!x.video && !x.dup && Long.bitCount(x.finger) > 7) {
          for (int b = 0; b < 4; b++) {
            int key = b * 65536 + (int) ((x.finger >>> (16 * b)) & 65535);
            ArrayDeque<Item> q = near.computeIfAbsent(key, z -> new ArrayDeque<>());
            if (!x.similar)
              for (Item a : q)
                if (Long.bitCount(a.finger ^ x.finger) <= 3 && !a.dup) {
                  a.similar = x.similar = true;
                  if (a.group == 0) a.group = ++group;
                  x.group = a.group;
                  break;
                }
            q.addFirst(x);
            if (q.size() > 40) q.removeLast();
          }
        }
      }
      return out;
    } finally {
      db.close();
      if (tess != null)
        try {
          tess.recycle();
        } catch (Throwable ignored) {
        }
    }
  }
}
