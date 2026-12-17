package cn.qingshi.local;

import java.util.*;
import java.util.regex.*;

class Study {
  static String[] labels = {"其他", "作业习题", "试卷", "教材笔记", "板书课件", "学习截图", "疑似纸页", "疑似板书", "手动归类"};
  int kind;
  boolean candidate, soft, guard;
  String why = "", subject = "";
  long finger;

  // Input is a 160px square used only for visual features.
  void visual(int[] px) {
    int white = 0, dark = 0, edges = 0, rows = 0, tone = 0;
    long lap = 0;
    int[] y = new int[px.length];
    for (int i = 0; i < px.length; i++) {
      int c = px[i], r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
      int v = y[i] = (r * 3 + g * 6 + b) / 10;
      if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) < 47) {
        tone++;
        if (v > 142) white++;
      }
      if (v < 118 && g >= r - 15) dark++;
    }
    for (int i = 1; i < 159; i++) {
      int n = 0;
      for (int j = 1; j < 159; j++) {
        int k = i * 160 + j;
        if (Math.abs(y[k] - y[k - 1]) > 32) n++;
        int z = 4 * y[k] - y[k - 1] - y[k + 1] - y[k - 160] - y[k + 160];
        lap += z * z;
      }
      if (n >= 5 && n < 93) rows++;
      edges += n;
    }
    soft = lap < 25000L * 65;
    for (int i = 0; i < 8; i++)
      for (int j = 0; j < 8; j++) {
        int diff = 0;
        for (int a = 0; a < 20; a++)
          for (int b = 0; b < 17; b++) {
            int k = (i * 20 + a) * 160 + j * 17 + b;
            diff += y[k] - y[k + 17];
          }
        finger = finger * 2 + (diff > 0 ? 1 : 0);
      }
    boolean page = white > 10100 && tone > 14900, board = dark > 13300;
    candidate = (page || board || tone > 18000) && rows >= 10 && edges > 135 && edges < 9300;
    if (candidate && (page || board) && rows > 22 && edges > 320) {
      kind = page ? 6 : 7;
      why = page ? "浅色底面，有多行深浅交错的笔画" : "深色底面，有多行亮色笔画";
    }
  }

  String match(String s, String re) {
    Matcher m = Pattern.compile(re).matcher(s);
    return m.find() ? m.group() : "";
  }

  void read(String raw, boolean shot) {
    String s = raw.replaceAll("\\s+", "");
    String safe =
        match(s, "身份证|学生证|银行卡|准考证|成绩单|收款|付款|支付|合同|证书|发票|密码|验证码|实验数据|实验记录|毕业证|学号|[0-9]{16,18}");
    if (!safe.isEmpty()) {
      guard = true;
      why = "可能包含证件、个人信息或重要记录";
      kind = 0;
      return;
    }
    String[][] subjects = {
      {"电路分析", "电路|电流|电阻|基尔霍夫|戴维南|电压"},
      {"概率统计", "概率|方差|随机变量|正态分布|置信区间"},
      {"高等数学", "微分|积分|导数|极限|级数|偏导数"},
      {"线性代数", "矩阵|行列式|特征值|向量组"},
      {"大学物理", "动量|加速度|磁场|动能|牛顿定律"},
      {"电子技术", "放大器|晶体管|逻辑门|触发器"},
      {"编程", "编程|算法|程序设计|数据结构"}
    };
    for (String[] pair : subjects)
      if (!match(s, pair[1]).isEmpty()) {
        subject = pair[0];
        break;
      }
    String[] clues = {
      "",
      "习题|作业|求解|解答|例题|练习题|证明下列|计算下列|下列各|如图所示|求出|已知|求证|解析[:：]|求下列|解方程|例[0-9]+|[0-9]+[.、]求",
      "试卷|答题卡|选择题|填空题|判断题|考试时间|满分|每题|得分",
      "定理|定义[0-9]|笔记|第[一二三四五六七八九十0-9]+章|教材|知识点",
      "教学目标|本节课|课件|本章小结|课程内容"
    };
    for (int i : new int[] {2, 1, 4, 3}) {
      String word = match(s, clues[i]);
      if (!word.isEmpty()) {
        kind = shot ? 5 : i;
        why = "识别到「" + word + "」";
        return;
      }
    }
    if (!subject.isEmpty()) {
      kind = shot ? 5 : kind == 7 ? 4 : 3;
      why = "识别到课程术语";
    }
  }
}
