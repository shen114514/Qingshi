package cn.qingshi.local;

import static android.view.ViewGroup.LayoutParams.*;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.*;
import android.os.*;
import android.provider.*;
import android.util.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

public class Main extends Activity {
  int bg, ink, sub, paper, green, mint, red, tab, filter = -1, age, limit = 100;
  boolean night, deep = true, video, sorting;
  String summary = "尚未扫描", query = "";
  SharedPreferences prefs;
  LinearLayout root, body;
  TextView status, action;
  List<Item> all = new ArrayList<>(), shown = new ArrayList<>(), pending = new ArrayList<>();
  Set<Item> picked = new LinkedHashSet<>();
  Scan scan;
  ThreadPoolExecutor pool =
      new ThreadPoolExecutor(
          2,
          2,
          20,
          TimeUnit.SECONDS,
          new LinkedBlockingQueue<>(80),
          new ThreadPoolExecutor.DiscardOldestPolicy());
  LruCache<String, Bitmap> cache =
      new LruCache<String, Bitmap>(18 * 1024 * 1024) {
        protected int sizeOf(String k, Bitmap b) {
          return b.getAllocationByteCount();
        }
      };
  ExecutorService worker = Executors.newSingleThreadExecutor();
  GridView grid;
  String[] cats = {
    "学习候选", "文字命中", "仅图像线索", "完全重复", "相似照片", "疑似模糊", "屏幕截图", "大文件", "视频", "聊天来源", "全部照片", "已保护",
    "已选清单"
  };

  protected void onCreate(Bundle b) {
    super.onCreate(b);
    prefs = getSharedPreferences("local", 0);
    deep = prefs.getBoolean("deep", true);
    video = prefs.getBoolean("video", false);
    theme();
    render();
  }

  void theme() {
    night = (getResources().getConfiguration().uiMode & 48) == 32;
    bg = night ? 0xff101d1c : 0xfff3f7f5;
    ink = night ? 0xffebf6f2 : 0xff153934;
    sub = night ? 0xffabc1bb : 0xff506d66;
    paper = night ? 0xff1b302d : Color.WHITE;
    mint = night ? 0xff254840 : 0xffd8f3e7;
    green = night ? 0xff84e2bd : 0xff096c58;
    red = night ? 0xffffaca1 : 0xffa13f35;
    getWindow().setStatusBarColor(bg);
    getWindow().setNavigationBarColor(paper);
    getWindow().getDecorView().setSystemUiVisibility(night ? 0 : 8208);
  }

  public void onConfigurationChanged(Configuration c) {
    super.onConfigurationChanged(c);
    theme();
    render();
  }

  protected void onDestroy() {
    if (scan != null) scan.stop = true;
    worker.shutdownNow();
    pool.shutdownNow();
    super.onDestroy();
  }

  int dp(int a) {
    return Math.round(a * getResources().getDisplayMetrics().density);
  }

  GradientDrawable round(int c, int r) {
    GradientDrawable d = new GradientDrawable();
    d.setCornerRadius(dp(r));
    d.setColor(c);
    return d;
  }

  LinearLayout box(boolean horizontal) {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(horizontal ? 0 : 1);
    if (horizontal) l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  void add(LinearLayout p, View v, int gap) {
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
    lp.topMargin = dp(gap);
    p.addView(v, lp);
  }

  void flex(LinearLayout p, View v) {
    p.addView(v, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
  }

  TextView txt(String s, int size, int color, boolean bold) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setIncludeFontPadding(false);
    t.setLineSpacing(dp(3), 1);
    if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
    return t;
  }

  TextView btn(String s, int c, int fg, Runnable go) {
    TextView t = txt(s, 15, fg, true);
    t.setBackground(round(c, 15));
    t.setGravity(17);
    t.setPadding(dp(12), dp(13), dp(12), dp(13));
    t.setOnClickListener(v -> go.run());
    return t;
  }

  void button(String s, Runnable r) {
    add(body, btn(s, paper, green, r), 9);
  }

  void title(String s) {
    add(body, txt(s, 19, ink, true), 22);
  }

  void info(String s) {
    add(body, txt(s, 13, sub, false), 9);
  }

  String size(long n) {
    return android.text.format.Formatter.formatFileSize(this, n);
  }

  long total(Collection<Item> l) {
    long n = 0;
    for (Item x : l) n += x.bytes;
    return n;
  }

  String date(long t) {
    return new SimpleDateFormat("yyyy.MM.dd", Locale.CHINA).format(new Date(t));
  }

  void toast(String s) {
    Toast.makeText(this, s, Toast.LENGTH_LONG).show();
  }

  void render() {
    if (isDestroyed()) return;
    root = box(false);
    root.setBackgroundColor(bg);
    setContentView(root);
    grid = null;
    if (filter >= 0) {
      gallery();
      return;
    }
    ScrollView sv = new ScrollView(this);
    body = box(false);
    body.setPadding(dp(19), dp(17), dp(19), dp(24));
    sv.addView(body);
    root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout top = box(true);
    flex(top, txt(new String[] {"轻拾", "学习资料", "媒体整理", "我的"}[tab], 28, ink, true));
    top.addView(btn("离线运行", mint, green, () -> about()));
    add(body, top, 0);
    if (tab == 0) home();
    if (tab == 1) {
      info("文字命中优先审核，纸页和板书线索可能包含普通照片。");
      card(0, "所有疑似学习照片");
      card(1, "课程术语、题干、试卷等");
      card(2, "可能包含手写作业和草稿纸");
      title("按内容查看");
      for (int i = 1; i < Study.labels.length; i++) card(20 + i, "");
      Set<String> subjects = new TreeSet<>();
      for (Item x : all) if (!x.subject.isEmpty() && kind(x) > 0) subjects.add(x.subject);
      if (!subjects.isEmpty()) {
        title("课程");
        for (String s : subjects)
          button(
              s,
              () -> {
                open(0);
                query = s;
                refresh();
              });
      }
    }
    if (tab == 2) {
      button("分析文件夹  ·  安装包、文档、压缩包", () -> launchFolder());
      button("系统应用管理", () -> launch(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)));
      info("仅统计获准访问的相册媒体。不同分类可能包含同一文件。");
      for (int i : new int[] {3, 4, 5, 6, 7, 8, 9, 10, 11})
        card(i, i == 3 ? "SHA-256 完整比对" : i == 4 ? "按画面指纹分组，注意不同页和批注" : i == 7 ? "可更改大小门槛" : "");
      button("打开系统存储管理", () -> launch(new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)));
    }
    if (tab == 3) settings();
    if (tab != 0 && all.isEmpty())
      button(
          "去首页扫描",
          () -> {
            tab = 0;
            render();
          });
    if (!picked.isEmpty()) button("查看已选  ·  " + picked.size() + " 项", () -> open(12));
    LinearLayout nav = box(true);
    nav.setBackgroundColor(paper);
    String[] names = {"首页", "学习", "文件", "我的"};
    for (int i = 0; i < 4; i++) {
      final int p = i;
      flex(
          nav,
          btn(
              names[i],
              i == tab ? mint : paper,
              i == tab ? green : sub,
              () -> {
                tab = p;
                render();
              }));
    }
    nav.setPadding(dp(10), dp(7), dp(10), dp(8));
    root.addView(nav);
  }

  void home() {
    StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
    long full = fs.getTotalBytes(), free = fs.getAvailableBytes();
    LinearLayout hero = box(false);
    hero.setPadding(dp(20), dp(19), dp(20), dp(20));
    hero.setBackground(round(0xff10594e, 25));
    add(hero, txt("内部存储   /   可用空间", 14, 0xffc0ebd9, false), 0);
    add(hero, txt(size(free), 35, -1, true), 4);
    ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    bar.setProgressTintList(ColorStateList.valueOf(0xffa6e8c6));
    bar.setProgress((int) (100 * (full - free) / full));
    add(hero, bar, 9);
    add(
        hero,
        txt("已用 " + size(full - free) + "    /    共 " + size(full), 13, 0xffd9f5ed, false),
        4);
    status = txt(summary, 14, -1, false);
    add(hero, status, 18);
    if (scan == null) {
      add(hero, btn(all.isEmpty() ? "开始扫描" : "重新扫描", 0xffbef4d6, 0xff104d41, this::request), 13);
    } else {
      LinearLayout row = box(true);
      flex(
          row,
          btn(
              scan.pause ? "继续" : "暂停",
              mint,
              green,
              () -> {
                scan.pause = !scan.pause;
                render();
              }));
      flex(
          row,
          btn(
              "取消",
              0xfffbe9e1,
              0xff99382b,
              () -> {
                scan.stop = true;
                summary = "正在停止…";
                status.setText(summary);
              }));
      add(hero, row, 12);
    }
    add(body, hero, 16);
    if (scan == null) {
      toggle(
          "中文文字识别",
          deep,
          b -> {
            deep = b;
            prefs.edit().putBoolean("deep", b).apply();
          });
      toggle(
          "同时扫描视频",
          video,
          b -> {
            video = b;
            prefs.edit().putBoolean("video", b).apply();
          });
    }
    info(scope() + "。" + (deep ? "首次识别较慢，可暂停。请保持应用在前台。" : "快速模式仅分析画面，不识别敏感文字。"));
    title("学习专项");
    card(0, "作业、习题、试卷和板书");
    title("快捷整理");
    card(3, "");
    card(6, "");
    card(7, "");
  }

  void toggle(String label, boolean val, Consumer<Boolean> changed) {
    Switch sw = new Switch(this);
    sw.setText(label);
    sw.setTextSize(16);
    sw.setTextColor(ink);
    sw.setChecked(val);
    sw.setMinHeight(dp(44));
    sw.setOnCheckedChangeListener(
        (v, b) -> {
          changed.accept(b);
          render();
        });
    add(body, sw, 4);
  }

  void about() {
    dialog(
        "本地识别",
        "照片只在设备上处理，无网络权限。中文 OCR 使用 Tesseract4Android 4.8.0 和 tessdata_fast"
            + " 简体中文模型。只缓存分类、图像指纹和校验值，不保存识别全文。\n\n"
            + "图像规则无法可靠识别所有手写字、人脸、证件、二维码或实验资料。请逐张检查后再操作。");
  }

  void dialog(String title, String msg) {
    new AlertDialog.Builder(this)
        .setTitle(title)
        .setMessage(msg)
        .setPositiveButton("知道了", null)
        .show();
  }

  void settings() {
    title("扫描与隐私");
    info(scope());
    button(
        "管理相册授权",
        () ->
            launch(
                new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()))));
    button("已保护文件", () -> open(11));
    button(
        "清空扫描索引",
        () -> {
          if (scan != null) {
            toast("请等扫描结束");
            return;
          }
          deleteDatabase("index.db");
          cache.evictAll();
          all.clear();
          picked.clear();
          summary = "已清空索引，保留保护与纠正记录";
          render();
        });
    button("识别说明与局限", this::about);
    title("最近一次处理");
    info(prefs.getString("last", "尚无处理记录"));
    info("移入回收站后仍会占用空间，请到系统相册的「最近删除」中查看或恢复。");
    button(
        "打开系统相册",
        () -> launch(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY)));
    info("轻拾   0.1.0     ·     Android 11+");
  }

  void launch(Intent i) {
    try {
      startActivity(i);
    } catch (Exception e) {
      toast("未找到对应应用，请从系统桌面打开");
    }
  }

  boolean perm(String name) {
    return checkSelfPermission("android.permission." + name) == 0;
  }

  boolean partial() {
    return Build.VERSION.SDK_INT >= 34 && perm("READ_MEDIA_VISUAL_USER_SELECTED");
  }

  boolean can(boolean v) {
    return Build.VERSION.SDK_INT < 33
        ? perm("READ_EXTERNAL_STORAGE")
        : perm(v ? "READ_MEDIA_VIDEO" : "READ_MEDIA_IMAGES");
  }

  String scope() {
    return (can(false) ? "图片已授权" : partial() ? "仅限所选媒体" : "图片待授权")
        + (video ? (can(true) ? " · 视频已授权" : " · 视频权限受限") : "");
  }

  void request() {
    if (!picked.isEmpty()) {
      new AlertDialog.Builder(this)
          .setMessage("重新扫描会清空当前选择，继续吗？")
          .setPositiveButton(
              "继续",
              (d, w) -> {
                picked.clear();
                ask();
              })
          .setNegativeButton("取消", null)
          .show();
    } else ask();
  }

  void ask() {
    if (can(false) && (!video || can(true))) {
      start();
      return;
    }
    ArrayList<String> ps = new ArrayList<>();
    if (Build.VERSION.SDK_INT < 33) ps.add("android.permission.READ_EXTERNAL_STORAGE");
    else {
      ps.add("android.permission.READ_MEDIA_IMAGES");
      if (video) ps.add("android.permission.READ_MEDIA_VIDEO");
      if (Build.VERSION.SDK_INT >= 34) ps.add("android.permission.READ_MEDIA_VISUAL_USER_SELECTED");
    }
    requestPermissions(ps.toArray(new String[0]), 2);
  }

  public void onRequestPermissionsResult(int code, String[] p, int[] r) {
    super.onRequestPermissionsResult(code, p, r);
    if (code == 2) start();
  }

  void start() {
    if (scan != null || !pending.isEmpty()) return;
    boolean im = can(false) || partial(), vi = video && (can(true) || partial());
    if (!im && !vi) {
      toast("需要相册权限，请在「我的」管理授权");
      return;
    }
    all = new ArrayList<>();
    picked.clear();
    summary = "正在准备…";
    Scan job =
        new Scan(
            getApplicationContext(),
            m ->
                runOnUiThread(
                    () -> {
                      if (scan != null) {
                        summary = m;
                        if (status != null) status.setText(m);
                      }
                    }));
    scan = job;
    render();
    worker.execute(
        () -> {
          try {
            ArrayList<Item> result = job.run(im, vi, deep);
            runOnUiThread(
                () -> {
                  all = result;
                  finishJob(
                      result.size()
                          + " 项  ·  "
                          + size(total(result))
                          + "  ·  缓存 "
                          + job.hits
                          + (job.errors > 0 ? "  ·  失败 " + job.errors : "")
                          + (job.ocrErrors > 0 ? "  ·  文字识别失败 " + job.ocrErrors : ""));
                });
          } catch (InterruptedException e) {
            runOnUiThread(() -> finishJob("扫描已取消，下次复用已完成的结果"));
          } catch (Exception | LinkageError e) {
            Log.e("Qingshi", "scan", e);
            runOnUiThread(() -> finishJob("扫描未完成，请检查权限与可用空间"));
          }
        });
  }

  void finishJob(String s) {
    scan = null;
    summary = s;
    filter = -1;
    render();
  }

  int kind(Item x) {
    return prefs.getInt("c" + x.key, x.kind);
  }

  boolean locked(Item x) {
    return x.star || x.guard || prefs.getBoolean("p" + x.key, false);
  }

  boolean match(Item x, int f) {
    if (f >= 20) return kind(x) == f - 20;
    switch (f) {
      case 0:
        return kind(x) > 0;
      case 1:
        return kind(x) > 0 && kind(x) <= 5 && x.kind > 0 && x.kind <= 5;
      case 2:
        return kind(x) == 6 || kind(x) == 7;
      case 3:
        return x.dup;
      case 4:
        return x.similar;
      case 5:
        return x.soft;
      case 6:
        return x.shot && !x.video;
      case 7:
        return x.bytes >= limit * 1000000L;
      case 8:
        return x.video;
      case 9:
        return x.chat;
      case 10:
        return !x.video;
      case 11:
        return locked(x);
      case 12:
        return picked.contains(x);
      default:
        return false;
    }
  }

  String label(int f) {
    return f >= 20 ? Study.labels[f - 20] : cats[f];
  }

  void card(int f, String detail) {
    int n = 0;
    long bytes = 0;
    for (Item x : all)
      if (match(x, f)) {
        bytes += x.bytes;
        n++;
      }
    if (f >= 20 && n == 0) return;
    LinearLayout card = box(false);
    card.setPadding(dp(16), dp(16), dp(16), dp(16));
    card.setBackground(round(f == 0 ? mint : paper, 19));
    LinearLayout row = box(true);
    flex(row, txt(label(f) + "   " + n, 16, ink, true));
    row.addView(txt(size(bytes) + "   ›", 15, green, true));
    card.addView(row);
    if (!detail.isEmpty()) add(card, txt(detail, 13, sub, false), 6);
    card.setOnClickListener(v -> open(f));
    add(body, card, 10);
  }

  void open(int f) {
    if (scan != null) {
      toast("扫描结束后可查看");
      return;
    }
    from = to = 0;
    filter = f;
    query = "";
    age = 0;
    sorting = f == 7;
    render();
  }

  String[] days = {"不限时间", "7 天前", "30 天前", "90 天前", "180 天前", "一年前"};

  void gallery() {
    LinearLayout head = box(true);
    head.setPadding(dp(8), dp(7), dp(8), 0);
    head.addView(btn("‹ 返回", bg, green, this::back));
    flex(head, txt(label(filter), 19, ink, true));
    head.addView(btn("学期", bg, green, this::choosePeriod));
    head.addView(btn("筛选", paper, green, this::options));
    add(root, head, 0);
    status = txt("", 13, sub, false);
    status.setPadding(dp(18), dp(8), dp(12), dp(10));
    add(root, status, 0);
    grid = new GridView(this);
    grid.setNumColumns(GridView.AUTO_FIT);
    grid.setColumnWidth(dp(112));
    grid.setHorizontalSpacing(dp(4));
    grid.setVerticalSpacing(dp(5));
    grid.setPadding(dp(8), 0, dp(8), 0);
    grid.setOnItemClickListener((a, b, p, id) -> preview(shown.get(p)));
    grid.setOnItemLongClickListener(
        (a, b, p, id) -> {
          select(shown.get(p));
          return true;
        });
    root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout foot = box(true);
    foot.setPadding(dp(10), dp(9), dp(10), dp(10));
    foot.addView(btn("归档", paper, green, this::exportMenu));
    foot.addView(
        btn(
            "清空",
            paper,
            green,
            () -> {
              picked.clear();
              update();
            }));
    action = btn("", mint, green, this::confirm);
    flex(foot, action);
    add(root, foot, 0);
    refresh();
  }

  void options() {
    LinearLayout panel = box(false);
    panel.setPadding(dp(22), 0, dp(22), 0);
    EditText e = new EditText(this);
    e.setHint("文件名、路径、课程或 yyyy.MM");
    e.setText(query);
    panel.addView(e);
    Spinner d = new Spinner(this);
    d.setAdapter(
        new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, days));
    d.setSelection(age);
    panel.addView(d);
    CheckBox sort = new CheckBox(this);
    sort.setText("按大小排序");
    sort.setChecked(sorting);
    if (filter != 3 && filter != 4) panel.addView(sort);
    Spinner l = new Spinner(this);
    Integer[] vals = {50, 100, 500, 1000};
    if (filter == 7) {
      panel.addView(txt("大小下限（MB）", 14, 0xff24483f, false));
      l.setAdapter(
          new ArrayAdapter<Integer>(this, android.R.layout.simple_spinner_dropdown_item, vals));
      l.setSelection(Arrays.asList(vals).indexOf(limit));
      panel.addView(l);
    }
    new AlertDialog.Builder(this)
        .setTitle("筛选条件")
        .setView(panel)
        .setPositiveButton(
            "应用",
            (a, b) -> {
              query = e.getText().toString().trim();
              age = d.getSelectedItemPosition();
              from = to = 0;
              sorting = sort.isChecked();
              if (filter == 7) limit = vals[l.getSelectedItemPosition()];
              refresh();
            })
        .setNegativeButton("取消", null)
        .show();
  }

  void refresh() {
    shown.clear();
    long threshold =
        System.currentTimeMillis() - new int[] {0, 7, 30, 90, 180, 365}[age] * 86400000L;
    for (Item x : all)
      if (match(x, filter)
          && (from == 0 || x.time >= from && x.time < to)
          && (age == 0 || x.time > 0 && x.time < threshold)
          && (query.isEmpty()
              || (x.name + x.path + x.subject + date(x.time))
                  .toLowerCase(Locale.ROOT)
                  .contains(query.toLowerCase(Locale.ROOT)))) shown.add(x);
    shown.sort(
        (a, b) ->
            filter == 3 || filter == 4
                ? Integer.compare(a.group, b.group)
                : sorting ? Long.compare(b.bytes, a.bytes) : Long.compare(b.time, a.time));
    status.setText(
        shown.size()
            + " 项  ·  "
            + size(total(shown))
            + "  ·  "
            + (from > 0 ? date(from) + " — " + date(to - 1) : days[age])
            + " "
            + query
            + (filter == 7 ? " ≥" + limit + "MB" : "")
            + "\n"
            + (shown.isEmpty() ? "没有符合条件的文件" : "点图预览，长按选择。跨页面保留选择。"));
    grid.setAdapter(new Tiles());
    count();
  }

  void count() {
    action.setText("审核已选 " + picked.size() + " 项  ·  " + size(total(picked)));
  }

  void update() {
    if (filter == 12) refresh();
    else {
      ((Tiles) grid.getAdapter()).notifyDataSetChanged();
      count();
    }
  }

  void select(Item x) {
    if (locked(x)) {
      toast("此项已保护");
      return;
    }
    if (!picked.remove(x)) {
      if (picked.size() >= 200) {
        toast("单次最多审核 200 项");
        return;
      }
      if (x.dup) {
        boolean keep = false;
        for (Item y : all) if (y != x && y.hash.equals(x.hash) && !picked.contains(y)) keep = true;
        if (!keep) {
          toast("相同文件至少保留一份");
          return;
        }
      }
      picked.add(x);
    }
    update();
  }

  void load(ImageView iv, Item x, boolean big) {
    String key = x.key + (big ? "large" : "thumb");
    iv.setTag(key);
    iv.setImageDrawable(null);
    Bitmap hit = cache.get(key);
    if (hit != null) {
      iv.setImageBitmap(hit);
      return;
    }
    pool.execute(
        () -> {
          try {
            Bitmap b =
                big && !x.video
                    ? Scan.decode(getContentResolver(), x.uri, 1800)
                    : getContentResolver()
                        .loadThumbnail(x.uri, new Size(big ? 900 : 320, big ? 900 : 320), null);
            if (!big) cache.put(key, b);
            runOnUiThread(
                () -> {
                  if (key.equals(iv.getTag())) iv.setImageBitmap(b);
                });
          } catch (Exception ignored) {
            runOnUiThread(
                () -> {
                  if (key.equals(iv.getTag())) iv.setContentDescription("预览不可用");
                });
          }
        });
  }

  class Tiles extends BaseAdapter {
    public int getCount() {
      return shown.size();
    }

    public Object getItem(int i) {
      return shown.get(i);
    }

    public long getItemId(int i) {
      return i;
    }

    public View getView(int i, View old, ViewGroup parent) {
      LinearLayout cell = (LinearLayout) old;
      if (cell == null) {
        cell = box(false);
        ImageView im = new ImageView(Main.this);
        im.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cell.addView(im, new LinearLayout.LayoutParams(-1, dp(119)));
        TextView cap = txt("", 12, ink, true);
        cap.setGravity(17);
        cap.setPadding(0, dp(6), 0, dp(6));
        cap.setSingleLine(true);
        cell.addView(cap);
      }
      Item x = shown.get(i);
      boolean sel = picked.contains(x);
      cell.setPadding(dp(3), dp(3), dp(3), dp(3));
      cell.setBackground(round(sel ? 0xff116858 : paper, 9));
      load((ImageView) cell.getChildAt(0), x, false);
      TextView cap = (TextView) cell.getChildAt(1);
      cap.setTextColor(sel ? -1 : ink);
      cap.setText(
          (locked(x) ? "保护 " : sel ? "✓ " : "")
              + ((filter == 3 || filter == 4) ? "组" + x.group + " " : x.video ? "视频 " : "")
              + size(x.bytes));
      return cell;
    }
  }

  void preview(Item x) {
    Dialog d = new Dialog(this, android.R.style.Theme_Material_NoActionBar);
    LinearLayout page = box(false);
    page.setBackgroundColor(0xff102724);
    page.setPadding(dp(14), dp(10), dp(14), dp(12));
    LinearLayout header = box(true);
    header.addView(btn("‹ 返回", 0, -1, d::dismiss));
    flex(header, txt(date(x.time) + "   " + size(x.bytes), 14, -1, false));
    int pos = shown.indexOf(x);
    if (pos > 0)
      header.addView(
          btn(
              "上一张",
              0,
              -1,
              () -> {
                d.dismiss();
                preview(shown.get(pos - 1));
              }));
    if (pos + 1 < shown.size())
      header.addView(
          btn(
              "下一张",
              0,
              -1,
              () -> {
                d.dismiss();
                preview(shown.get(pos + 1));
              }));
    page.addView(header);
    ImageView pic = new ImageView(this);
    pic.setScaleType(ImageView.ScaleType.FIT_CENTER);
    load(pic, x, true);
    page.addView(pic, new LinearLayout.LayoutParams(-1, 0, 1));
    if (x.video)
      pic.setOnClickListener(
          v ->
              launch(
                  new Intent(Intent.ACTION_VIEW)
                      .setDataAndType(x.uri, "video/*")
                      .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)));
    else {
      ScaleGestureDetector pinch =
          new ScaleGestureDetector(
              this,
              new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                public boolean onScale(ScaleGestureDetector g) {
                  float s = Math.max(1, Math.min(5, pic.getScaleX() * g.getScaleFactor()));
                  pic.setPivotX(g.getFocusX());
                  pic.setPivotY(g.getFocusY());
                  pic.setScaleX(s);
                  pic.setScaleY(s);
                  return true;
                }
              });
      pic.setOnTouchListener(
          (v, ev) -> {
            pinch.onTouchEvent(ev);
            if (ev.getAction() == MotionEvent.ACTION_UP) {
              v.setScaleX(1);
              v.setScaleY(1);
            }
            return true;
          });
    }
    LinearLayout details = box(false);
    details.setBackgroundColor(0xff102724);
    add(
        details,
        txt(
            (x.video ? "视频 · 点图播放" : Study.labels[kind(x)])
                + "   "
                + x.subject
                + (locked(x) ? "   已保护" : ""),
            19,
            -1,
            true),
        10);
    TextView info =
        txt(
            (x.star ? "系统收藏  " : "")
                + (prefs.contains("c" + x.key) ? "分类已手动调整" : x.why)
                + "\n"
                + x.path
                + x.name,
            13,
            0xffc6e4d9,
            false);
    info.setMaxLines(4);
    add(details, info, 6);
    LinearLayout tools = box(true);
    if (!x.video)
      flex(
          tools,
          btn(
              "改分类",
              0,
              0xffa9f2d5,
              () ->
                  new AlertDialog.Builder(this)
                      .setItems(
                          Study.labels,
                          (a, b) -> {
                            prefs.edit().putInt("c" + x.key, b).apply();
                            d.dismiss();
                            refresh();
                          })
                      .show()));
    if (!x.star && !x.guard)
      flex(
          tools,
          btn(
              locked(x) ? "解除保护" : "保护",
              0,
              0xffa9f2d5,
              () -> {
                prefs.edit().putBoolean("p" + x.key, !locked(x)).apply();
                picked.remove(x);
                d.dismiss();
                refresh();
              }));
    if (!locked(x))
      flex(
          tools,
          btn(
              picked.contains(x) ? "取消选择" : "选择",
              0xffbdf5d9,
              0xff114d41,
              () -> {
                select(x);
                d.dismiss();
              }));
    add(details, tools, 12);
    page.addView(details);
    d.setContentView(page);
    d.show();
  }

  void back() {
    filter = -1;
    render();
  }

  public void onBackPressed() {
    if (filter >= 0) back();
    else if (tab != 0) {
      tab = 0;
      render();
    } else super.onBackPressed();
  }

  void confirm() {
    if (picked.isEmpty()) {
      toast("长按图片或在预览中选择");
      return;
    }
    if (filter != 12 || from != 0 || age != 0 || !query.isEmpty()) {
      open(12);
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("移入系统回收站？")
        .setMessage(
            "共 "
                + picked.size()
                + " 项，合计 "
                + size(total(picked))
                + "。请确认已检查所有照片和视频。回收站仍占空间，系统可能在保留期后永久删除。")
        .setPositiveButton("继续系统确认", (a, b) -> trash())
        .setNegativeButton("返回检查", null)
        .show();
  }

  ArrayList<Item> exporting;
  int format;

  void exportMenu() {
    if (picked.isEmpty()) {
      toast("请先选择学习照片");
      return;
    }
    for (Item x : picked)
      if (x.video) {
        toast("请先取消选择视频");
        return;
      }
    if (picked.size() > 60) {
      toast("为限制内存，每次最多归档 60 张");
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("按选择顺序导出 · 保留原图")
        .setItems(
            new String[] {"合并 PDF（长边 1600 像素）", "原图 ZIP", "压缩图 ZIP（长边 1600，质量 82）"},
            (d, w) -> {
              format = w;
              exporting = new ArrayList<>(picked);
              String name = "轻拾-" + System.currentTimeMillis() + (w == 0 ? ".pdf" : ".zip");
              try {
                startActivityForResult(
                    new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType(w == 0 ? "application/pdf" : "application/zip")
                        .putExtra(Intent.EXTRA_TITLE, name),
                    41);
              } catch (Exception e) {
                toast("无法打开文件保存器");
              }
            })
        .show();
  }

  void writeArchive(Uri dest) {
    final int mode = format;
    final List<Item> list = exporting;
    if (list == null) {
      toast("选择已失效，请重试");
      return;
    }
    ProgressDialog wait =
        ProgressDialog.show(this, "整理中", "正在写入 " + list.size() + " 张图片，请保持前台", true, false);
    worker.execute(
        () -> {
          String msg;
          try {
            File tmp = File.createTempFile("archive", ".tmp", getCacheDir());
            try {
              if (mode == 0) {
                android.graphics.pdf.PdfDocument doc = new android.graphics.pdf.PdfDocument();
                try (OutputStream stream = new FileOutputStream(tmp)) {
                  int idx = 0;
                  for (Item x : list) {
                    Bitmap b = Scan.decode(getContentResolver(), x.uri, 1600);
                    int w = b.getWidth(), h = b.getHeight();
                    android.graphics.pdf.PdfDocument.Page page =
                        doc.startPage(
                            new android.graphics.pdf.PdfDocument.PageInfo.Builder(w, h, ++idx)
                                .create());
                    page.getCanvas().drawColor(-1);
                    page.getCanvas().drawBitmap(b, null, new Rect(0, 0, w, h), null);
                    doc.finishPage(page);
                    b.recycle();
                  }
                  doc.writeTo(stream);
                } finally {
                  doc.close();
                }
                try (ParcelFileDescriptor fd =
                        ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY);
                    android.graphics.pdf.PdfRenderer check =
                        new android.graphics.pdf.PdfRenderer(fd)) {
                  if (check.getPageCount() != list.size()) throw new IOException();
                }
              } else {
                try (java.util.zip.ZipOutputStream zip =
                    new java.util.zip.ZipOutputStream(new FileOutputStream(tmp))) {
                  zip.setLevel(1);
                  int idx = 0;
                  for (Item x : list) {
                    String filename =
                        String.format(Locale.ROOT, "%03d_", ++idx)
                            + (mode == 1
                                ? x.name.replace('/', '_').replace('\\', '_')
                                : date(x.time) + ".jpg");
                    zip.putNextEntry(new java.util.zip.ZipEntry(filename));
                    if (mode == 1) {
                      try (InputStream in = getContentResolver().openInputStream(x.uri)) {
                        if (copy(in, zip) != x.bytes) throw new IOException();
                      }
                    } else {
                      Bitmap b = Scan.decode(getContentResolver(), x.uri, 1600);
                      boolean ok = b.compress(Bitmap.CompressFormat.JPEG, 82, zip);
                      b.recycle();
                      if (!ok) throw new IOException();
                    }
                    zip.closeEntry();
                  }
                }
                try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(tmp)) {
                  if (z.size() != list.size()) throw new IOException();
                }
              }
              java.security.MessageDigest src = java.security.MessageDigest.getInstance("SHA-256"),
                  dst = java.security.MessageDigest.getInstance("SHA-256");
              try (InputStream in =
                      new java.security.DigestInputStream(new FileInputStream(tmp), src);
                  OutputStream stream = getContentResolver().openOutputStream(dest, "wt")) {
                copy(in, stream);
              }
              try (InputStream in =
                  new java.security.DigestInputStream(
                      getContentResolver().openInputStream(dest), dst)) {
                byte[] buf = new byte[65536];
                while (in.read(buf) > 0) {}
              }
              if (!Arrays.equals(src.digest(), dst.digest())) throw new IOException();
              msg = "已导出 " + list.size() + " 张，文件 " + size(tmp.length()) + "，已核验写入，原图保留";
            } finally {
              tmp.delete();
            }
          } catch (Exception | OutOfMemoryError e) {
            msg = "导出或校验失败，目标文件可能不完整。原图已保留。";
          }
          String result = msg;
          runOnUiThread(
              () -> {
                if (!isDestroyed()) {
                  wait.dismiss();
                  dialog("归档结果", result);
                }
              });
        });
  }

  static long copy(InputStream in, OutputStream out) throws IOException {
    byte[] buf = new byte[65536];
    long len = 0;
    int n;
    while ((n = in.read(buf)) > 0) {
      out.write(buf, 0, n);
      len += n;
    }
    return len;
  }

  long from, to;

  void choosePeriod() {
    Calendar c = Calendar.getInstance();
    new DatePickerDialog(
            this,
            (v, y, m, d) -> {
              Calendar start = Calendar.getInstance();
              start.clear();
              start.set(y, m, d);
              DatePickerDialog end =
                  new DatePickerDialog(
                      this,
                      (a, yy, mm, dd) -> {
                        Calendar stop = Calendar.getInstance();
                        stop.clear();
                        stop.set(yy, mm, dd);
                        stop.add(Calendar.DAY_OF_YEAR, 1);
                        if (!stop.after(start)) {
                          toast("结束日期须不早于开始日期");
                          return;
                        }
                        from = start.getTimeInMillis();
                        to = stop.getTimeInMillis();
                        age = 0;
                        refresh();
                      },
                      c.get(1),
                      c.get(2),
                      c.get(5));
              end.setTitle("学期结束日期");
              end.show();
            },
            c.get(1),
            c.get(2),
            1)
        .show();
  }

  void launchFolder() {
    try {
      startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 42);
    } catch (Exception e) {
      toast("系统不支持选择文件夹");
    }
  }

  void trash() {
    if (!pending.isEmpty()) return;
    pending = new ArrayList<>(picked);
    ArrayList<Item> batch = new ArrayList<>(pending);
    action.setEnabled(false);
    worker.execute(
        () -> {
          ArrayList<Uri> uris = new ArrayList<>();
          Scan s = new Scan(getApplicationContext(), m -> {});
          for (Item x : batch) {
            if (locked(x) || !s.unchanged(x)) break;
            if (x.dup) {
              boolean safe = false;
              for (Item y : all)
                if (y != x && y.hash.equals(x.hash) && !batch.contains(y) && s.unchanged(y)) {
                  safe = true;
                  break;
                }
              if (!safe) break;
            }
            uris.add(x.uri);
          }
          runOnUiThread(
              () -> {
                if (isDestroyed()) return;
                action.setEnabled(true);
                if (uris.size() != batch.size()
                    || !picked.equals(new LinkedHashSet<>(batch))
                    || filter != 12) {
                  pending.clear();
                  toast("文件、权限或选择已变化，操作已停止，请重新扫描");
                  return;
                }
                try {
                  startIntentSenderForResult(
                      MediaStore.createTrashRequest(getContentResolver(), uris, true)
                          .getIntentSender(),
                      8,
                      null,
                      0,
                      0,
                      0);
                } catch (Exception e) {
                  pending.clear();
                  toast("无法请求系统回收站，未执行永久删除");
                }
              });
        });
  }

  protected void onActivityResult(int req, int res, Intent data) {
    super.onActivityResult(req, res, data);
    if (req == 42) {
      if (res == RESULT_OK && data != null && data.getData() != null)
        new Folder(this).inspect(data.getData());
      return;
    }
    if (req == 41) {
      if (res == RESULT_OK && data != null && data.getData() != null) writeArchive(data.getData());
      return;
    }
    if (req != 8) return;
    if (res != RESULT_OK) {
      pending.clear();
      toast("已取消");
      return;
    }
    int count = pending.size();
    picked.clear();
    pending.clear();
    all.clear();
    cache.evictAll();
    filter = -1;
    tab = 0;
    summary = "系统已确认移入回收站 " + count + " 项，请重新扫描";
    prefs.edit().putString("last", date(System.currentTimeMillis()) + "  " + summary).apply();
    render();
    toast(summary);
  }
}
