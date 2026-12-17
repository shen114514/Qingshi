package cn.qingshi.local;

import android.app.*;
import android.content.*;
import android.database.*;
import android.net.*;
import android.provider.DocumentsContract;
import android.widget.*;
import java.io.*;
import java.security.*;
import java.util.*;

class Folder {
  static class Entry {
    Uri uri;
    String name, mime, path, kind;
    long bytes;
    int group;
  }

  Main a;
  volatile boolean stop;
  int errors;
  String[] types = {"全部", "重复", "安装包", "文档", "压缩包", "音频", "视频", "图片", "其他"};

  Folder(Main activity) {
    a = activity;
  }

  String classify(String name, String mime) {
    String n = name.toLowerCase(Locale.ROOT);
    if (n.matches(".*\\.(apk|xapk|apks|apkm)$")) return types[2];
    if (n.matches(".*\\.(pdf|docx?|xlsx?|pptx?|txt|md|csv|epub|wps)$")) return types[3];
    if (n.matches(".*\\.(zip|rar|7z|gz|tar|bz2)$")) return types[4];
    if (mime.startsWith("audio/")) return types[5];
    if (mime.startsWith("video/")) return types[6];
    if (mime.startsWith("image/")) return types[7];
    return types[8];
  }

  void inspect(Uri tree) {
    ProgressDialog wait =
        ProgressDialog.show(a, "只读分析", "正在查找文件和完全重复的副本", true, true, d -> stop = true);
    a.worker.execute(
        () -> {
          List<Entry> list = new ArrayList<>();
          HashMap<Long, Integer> sizes = new HashMap<>();
          HashSet<String> seen = new HashSet<>();
          ArrayDeque<String[]> q = new ArrayDeque<>();
          q.add(new String[] {DocumentsContract.getTreeDocumentId(tree), ""});
          while (!q.isEmpty() && !stop) {
            String[] dir = q.remove();
            try (Cursor c =
                a.getContentResolver()
                    .query(
                        DocumentsContract.buildChildDocumentsUriUsingTree(tree, dir[0]),
                        new String[] {"document_id", "_display_name", "mime_type", "_size"},
                        null,
                        null,
                        null)) {
              while (!stop && c != null && c.moveToNext()) {
                String id = c.getString(0), name = c.getString(1), type = c.getString(2);
                if (!seen.add(id)) continue;
                if ("vnd.android.document/directory".equals(type)) {
                  q.add(new String[] {id, dir[1] + name + "/"});
                  continue;
                }
                Entry e = new Entry();
                e.name = name;
                e.mime = type;
                e.path = dir[1] + name;
                e.uri = DocumentsContract.buildDocumentUriUsingTree(tree, id);
                e.bytes = c.getLong(3);
                e.kind = classify(name, type);
                sizes.merge(e.bytes, 1, Integer::sum);
                list.add(e);
              }
            } catch (Exception ex) {
              errors++;
            }
          }
          Map<String, Entry> hashes = new HashMap<>();
          byte[] buf = new byte[131072];
          int group = 0;
          for (Entry e : list) {
            if (stop) return;
            if (e.bytes <= 0 || sizes.get(e.bytes) < 2) continue;
            try (InputStream in = a.getContentResolver().openInputStream(e.uri)) {
              MessageDigest md = MessageDigest.getInstance("SHA-256");
              int n;
              long total = 0;
              while ((n = in.read(buf)) > 0) {
                if (stop) return;
                md.update(buf, 0, n);
                total += n;
              }
              if (total != e.bytes) {
                errors++;
                continue;
              }
              String key = android.util.Base64.encodeToString(md.digest(), 2);
              Entry previous = hashes.putIfAbsent(key, e);
              if (previous != null) {
                if (previous.group == 0) previous.group = ++group;
                e.group = previous.group;
              }
            } catch (Exception ex) {
              errors++;
            }
          }
          list.sort((l, r) -> Long.compare(r.bytes, l.bytes));
          a.runOnUiThread(
              () -> {
                if (!stop && !a.isDestroyed()) {
                  wait.dismiss();
                  show(list, tree);
                }
              });
        });
  }

  void show(List<Entry> all, Uri tree) {
    String[] rows = new String[types.length];
    for (int i = 0; i < types.length; i++) {
      long bytes = 0;
      int count = 0;
      for (Entry e : all)
        if (i == 0 || i == 1 && e.group > 0 || e.kind.equals(types[i])) {
          count++;
          bytes += e.bytes;
        }
      rows[i] = types[i] + "   " + count + " 项     " + a.size(bytes);
    }
    new AlertDialog.Builder(a)
        .setTitle("只读分析  ·  跳过异常 " + errors + " 项")
        .setItems(
            rows,
            (d, i) -> {
              List<Entry> items = new ArrayList<>();
              for (Entry e : all)
                if (i == 0 || i == 1 && e.group > 0 || e.kind.equals(types[i])) items.add(e);
              if (i == 1) items.sort(Comparator.comparingInt(e -> e.group));
              String[] files = new String[items.size()];
              int idx = 0;
              for (Entry e : items)
                files[idx++] =
                    (e.group > 0 ? "组 " + e.group + "   " : "") + a.size(e.bytes) + "\n" + e.path;
              new AlertDialog.Builder(a)
                  .setTitle(types[i] + " · 点击查看路径")
                  .setItems(
                      files,
                      (b, k) ->
                          a.dialog(items.get(k).name, items.get(k).path + "\n请在系统文件管理器中核对后处理。"))
                  .setPositiveButton("返回分类", (b, k) -> show(all, tree))
                  .setNeutralButton(
                      "打开目录",
                      (b, k) ->
                          a.launch(
                              new Intent(Intent.ACTION_VIEW)
                                  .setDataAndType(
                                      DocumentsContract.buildDocumentUriUsingTree(
                                          tree, DocumentsContract.getTreeDocumentId(tree)),
                                      "vnd.android.document/directory")
                                  .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)))
                  .show();
            })
        .setPositiveButton("完成", null)
        .show();
  }
}
