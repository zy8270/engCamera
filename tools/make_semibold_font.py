# -*- coding: utf-8 -*-
"""生成「今日·打卡2」模板用的两份字体（2026-12-08 用户需求「文字字体要高仿」）。

参考图里 CJK 是半粗、数字/经纬度是常规偏细（中文字重天生比拉丁重一档才对得上观感），
所以拆成两份：

1. `noto_sc_semibold.ttf`（wght=600，GB2312 全集）：备注/标签/地点等 CJK 文本。
   项目已有的 noto_sc_badge.ttf 是 wght=700（角标/巡逻标题用），比参考图明显重；
   实测参考图「时」的墨迹覆盖率 0.434，Noto wght=600 恰为 0.434、700 为 0.474。
2. `noto_latin_medium.ttf`（wght=500，仅 ASCII + 度符号）：时间/经纬度等数字行。
   参考图「0」墨迹覆盖率 0.465，Noto 500 = 0.486、600 = 0.527（600 明显偏粗）。

来源：Windows 自带 NotoSansSC-VF.ttf（可变字体）实例化后子集化。
CJK 那份必须覆盖 GB2312 全集——备注是用户自由输入，只收固定文案会回退系统字体。

用法：
    python -I tools/make_semibold_font.py
"""
import os
import sys

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

SRC_CANDIDATES = [
    r"C:\Windows\Fonts\NotoSansSC-VF.ttf",
    r"C:\Windows\Fonts\msyhbd.ttc",
]
DST = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "app", "src", "main", "assets", "fonts", "noto_sc_semibold.ttf",
)
DST_LATIN = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "app", "src", "main", "assets", "fonts", "noto_latin_medium.ttf",
)

WEIGHT = 600
LATIN_WEIGHT = 500
SIZE_WARN = 3 * 1024 * 1024


def gb2312_unicodes() -> list:
    codes = []
    for hi in range(0xB0, 0xF8):
        for lo in range(0xA1, 0xFF):
            try:
                codes.append(ord(bytes([hi, lo]).decode("gb2312")))
            except UnicodeDecodeError:
                pass
    return codes


def extra_unicodes() -> list:
    codes = list(range(0x20, 0x7F))
    codes += list(range(0xA0, 0x100))
    codes += list(range(0x2000, 0x206F))
    codes += list(range(0x3000, 0x3040))
    codes += list(range(0xFF00, 0xFFF0))
    # 经纬度行用到的度符号
    codes += [0x00B0]
    return codes


def find_source() -> str:
    for p in SRC_CANDIDATES:
        if os.path.exists(p):
            return p
    sys.exit("找不到 CJK 源字体，请手动指定 NotoSansSC-VF.ttf 路径")


def main() -> None:
    src = find_source()
    print("源字体:", src)

    font = TTFont(src)
    if "fvar" in font:
        print(f"实例化 wght={WEIGHT} …")
        font = instancer.instantiateVariableFont(font, {"wght": WEIGHT}, inplace=False)

    unicodes = sorted(set(gb2312_unicodes()) | set(extra_unicodes()))
    print(f"子集目标 {len(unicodes)} 个码位")

    opts = subset.Options()
    opts.layout_features = ["*"]
    opts.name_IDs = ["*"]
    opts.name_legacy = True
    opts.notdef_outline = True
    opts.recalc_bounds = True
    opts.drop_tables += ["DSIG"]

    sub = subset.Subsetter(options=opts)
    sub.populate(unicodes=unicodes)
    sub.subset(font)

    os.makedirs(os.path.dirname(DST), exist_ok=True)
    font.save(DST)

    size = os.path.getsize(DST)
    print(f"已生成 {DST}  ({size / 1024 / 1024:.2f} MB)")
    if size > SIZE_WARN:
        print(f"⚠ 体积超过 {SIZE_WARN / 1024 / 1024:.0f}MB 预警线")

    check = TTFont(DST)
    cmap = check.getBestCmap()
    must = "生态环境行政执法时间地点经纬度°0123456789NSEW:,."
    missing = [c for c in must if ord(c) not in cmap]
    if missing:
        sys.exit(f"子集缺字: {''.join(missing)}")
    print("字形自检通过")
    print("字重:", check["OS/2"].usWeightClass)

    # ---- 第二份：数字/经纬度行用的拉丁半粗（仅 ASCII + 度符号） ----
    latin_src = TTFont(src)
    if "fvar" in latin_src:
        print(f"实例化拉丁 wght={LATIN_WEIGHT} …")
        latin_src = instancer.instantiateVariableFont(latin_src, {"wght": LATIN_WEIGHT}, inplace=False)
    latin_codes = list(range(0x20, 0x7F)) + [0x00B0, 0x00B7, 0x00B1, 0x2103]
    latin_sub = subset.Subsetter(options=opts)
    latin_sub.populate(unicodes=latin_codes)
    latin_sub.subset(latin_src)
    latin_src.save(DST_LATIN)
    lsize = os.path.getsize(DST_LATIN)
    print(f"已生成 {DST_LATIN}  ({lsize / 1024:.0f} KB)")
    lcheck = TTFont(DST_LATIN)
    lcmap = lcheck.getBestCmap()
    lmust = "0123456789:.,°NSEW-+"
    lmissing = [c for c in lmust if ord(c) not in lcmap]
    if lmissing:
        sys.exit(f"拉丁子集缺字: {''.join(lmissing)}")
    print("拉丁字形自检通过；字重:", lcheck["OS/2"].usWeightClass)


if __name__ == "__main__":
    main()
