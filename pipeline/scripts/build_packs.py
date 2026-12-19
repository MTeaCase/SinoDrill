#!/usr/bin/env python3
"""SinoDrill Deterministic Pack Compiler (build_packs.py).

Ingests ONLY verified open-licensed sources under pipeline/sources/:
  - fangkuai-wenyan (MIT): 129 shici, 18 xuci, 3 compare, 61 TongBian HS passages
  - guanfu-wenyanwen-fanyi (MIT): SKILL.md grammar/xuci/tongjia/gujin/syntax tables
  - shuowen (Apache-2.0): 9,833 Shuowen Jiezi entries
  - kaiyuan-small-seal-font (SIL OFL-1.1 + Unicode-3.0): normalized Small Seal SVGs
  - junior-middle-school-poetry (CC BY-SA 4.0): TITLE LIST ONLY for junior_core tagging
    (NO CC-BY-SA text or JSON is copied into any output pack)

Emits strictly schema-valid packs under public/packs/:
  - public/packs/core-exam-v1/
  - public/packs/textbook-hs-{req1,req2,opt1,opt2,opt3}-v1/
  - public/packs/textbook-g{7a,7b,8a,8b,9a,9b}-v1/ (planned volume placeholders)
  - public/packs/registry.json
"""

from __future__ import annotations

import glob
import hashlib
import json
import os
import re
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Set, Tuple

import opencc
from pypinyin import Style, pinyin as get_pinyin

from seal_extractor import SealExtractor
from shuowen_index import ShuowenIndex
from build_extra_dict import build_extra_shuowen_pack

ROOT = Path(__file__).resolve().parent.parent.parent
PIPELINE_DIR = ROOT / "pipeline"
SOURCES_DIR = PIPELINE_DIR / "sources"
FANGKUAI_ASSETS = SOURCES_DIR / "fangkuai-wenyan" / "app" / "src" / "main" / "assets"
GUANFU_SKILL = SOURCES_DIR / "guanfu-wenyanwen-fanyi" / "SKILL.md"
JUNIOR_POETRY_JSON = SOURCES_DIR / "junior-middle-school-poetry" / "poetry.json"
OVERRIDES_MAINLAND = PIPELINE_DIR / "curriculum" / "mainland_pronunciation_overrides.json"
LOCKED_OVERRIDES = PIPELINE_DIR / "overrides" / "locked_overrides.json"
PACKS_OUT = ROOT / "public" / "packs"

CC_S2T = opencc.OpenCC("s2t")

# Official Mainland Gaokao 18 Xuci (教育部考试大纲常见18文言虚词)
GAOKAO_18_XUCI: List[str] = [
    "而", "何", "乎", "乃", "其", "且", "若", "所", "为",
    "焉", "也", "以", "因", "于", "与", "则", "者", "之",
]

# High-frequency Junior High / Zhongkao overlapping core entries (初高中衔接核心词)
ZHONGKAO_CORE_CHARS: Set[str] = set(
    "爱安鄙兵病察朝诚乘辞从达殆当道得度复负盖故顾固过何恨胡或及即疾既假间见解举绝堪克类怜"
    "莫乃内期奇迁请穷去劝却然如若善少胜使是适书孰属数率说私素汤涕徒亡王望恶微悉相谢信兴行"
    "幸修徐许阳要宜易遗阴右再造知致质治诸走左坐曾尝独"
    "而乎乃其且所为焉也以因于与则者之虽遂卒"
)

# Standard TongBian Junior High classical prose/poetry work titles (used solely for stage tagging)
JUNIOR_TONGBIAN_WORKS: Set[str] = {
    "论语", "论语·学而", "论语十二章", "咏雪", "陈太丘与友期行", "诫子书", "狼", "穿井得一人",
    "杞人忧天", "孙权劝学", "木兰诗", "卖油翁", "陋室铭", "爱莲说", "河中石兽", "活板",
    "三峡", "答谢中书书", "记承天寺夜游", "与朱元思书", "得道多助", "得道多助，失道寡助",
    "富贵不能淫", "生于忧患，死于安乐", "愚公移山", "周亚夫军细柳", "桃花源记", "小石潭记",
    "核舟记", "北冥有鱼", "庄子与惠子游于濠梁之上", "虽有嘉肴", "大道之行也", "马说",
    "岳阳楼记", "醉翁亭记", "湖心亭看雪", "鱼我所欲也", "唐雎不辱使命", "送东阳马生序",
    "曹刿论战", "邹忌讽齐王纳谏", "出师表", "陈涉世家", "为学", "晏子使楚", "观沧海",
    "次北固山下", "望岳", "登飞来峰", "木兰辞", "伤仲永", "口技", "满井游记", "捕蛇者说",
    "扁鹊见蔡桓公", "公输", "隆中对", "伯牙鼓琴", "书戴嵩画牛", "两小儿辩日",
}

# Explicit orthodox traditional form overrides for single-branch simplified chars
# where default OpenCC s2t could be ambiguous in classical Chinese context.
CANONICAL_TRAD_OVERRIDE: Dict[str, str] = {
    "于": "於",
    "适": "適",
    "当": "當",
    "为": "為",
    "与": "與",
    "盖": "蓋",
    "弥": "彌",
    "辞": "辭",
    "胜": "勝",
    "数": "數",
    "恶": "惡",
    "谢": "謝",
    "遗": "遺",
    "诸": "諸",
    "识": "識",
    "归": "歸",
    "尝": "嘗",
    "独": "獨",
    "贷": "貸",
    "虽": "雖",
    "说": "說",
    "间": "間",
    "属": "屬",
    "见": "見",
    "穷": "窮",
    "劝": "勸",
    "却": "卻",
    "达": "達",
    "负": "負",
    "顾": "顧",
    "过": "過",
    "怜": "憐",
    "内": "內",
    "书": "書",
    "汤": "湯",
    "阳": "陽",
    "阴": "陰",
    "贼": "賊",
    "质": "質",
    "举": "舉",
    "兴": "興",
    "迁": "遷",
    "爱": "愛",
    "绝": "絕",
    "诚": "誠",
    "从": "從",
    "进": "進",
    "书": "書",
    "实": "實",
    "无": "無",
    "则": "則",
    "发": "發",
    "复": "復",
}

# Senior High textbook volume mapping from fangkuai-wenyan texts_*.json
HS_VOLUMES: List[Dict[str, Any]] = [
    {
        "file": "texts_bx1.json",
        "pack_id": "textbook-hs-req1-v1",
        "volume": "hs_req1",
        "wordbook_id": "wb_tb_hs_req1",
        "title": "统编版高中语文必修上册文言精读包",
        "wb_title": "高中必修上册文言核心词",
        "book_label": "必修上册",
        "order": 10,
    },
    {
        "file": "texts_bx2.json",
        "pack_id": "textbook-hs-req2-v1",
        "volume": "hs_req2",
        "wordbook_id": "wb_tb_hs_req2",
        "title": "统编版高中语文必修下册文言精读包",
        "wb_title": "高中必修下册文言核心词",
        "book_label": "必修下册",
        "order": 11,
    },
    {
        "file": "texts_xb1.json",
        "pack_id": "textbook-hs-opt1-v1",
        "volume": "hs_opt1",
        "wordbook_id": "wb_tb_hs_opt1",
        "title": "统编版高中语文选择性必修上册文言精读包",
        "wb_title": "高中选择性必修上册文言核心词",
        "book_label": "选择性必修上册",
        "order": 12,
    },
    {
        "file": "texts_xb2.json",
        "pack_id": "textbook-hs-opt2-v1",
        "volume": "hs_opt2",
        "wordbook_id": "wb_tb_hs_opt2",
        "title": "统编版高中语文选择性必修中册文言精读包",
        "wb_title": "高中选择性必修中册文言核心词",
        "book_label": "选择性必修中册",
        "order": 13,
    },
    {
        "file": "texts_xb3.json",
        "pack_id": "textbook-hs-opt3-v1",
        "volume": "hs_opt3",
        "wordbook_id": "wb_tb_hs_opt3",
        "title": "统编版高中语文选择性必修下册文言精读包",
        "wb_title": "高中选择性必修下册文言核心词",
        "book_label": "选择性必修下册",
        "order": 14,
    },
]

# Junior High TongBian textbook volume placeholders (for registry catalog completeness)
JUNIOR_PLANNED_VOLUMES: List[Dict[str, str]] = [
    {"pack_id": "textbook-g7a-v1", "volume": "g7a", "title": "统编版七年级上册文言精读包"},
    {"pack_id": "textbook-g7b-v1", "volume": "g7b", "title": "统编版七年级下册文言精读包"},
    {"pack_id": "textbook-g8a-v1", "volume": "g8a", "title": "统编版八年级上册文言精读包"},
    {"pack_id": "textbook-g8b-v1", "volume": "g8b", "title": "统编版八年级下册文言精读包"},
    {"pack_id": "textbook-g9a-v1", "volume": "g9a", "title": "统编版九年级上册文言精读包"},
    {"pack_id": "textbook-g9b-v1", "volume": "g9b", "title": "统编版九年级下册文言精读包"},
]

# Curated primary definitions for the 7 official Gaokao 18 Xuci not present in fangkuai xuci.json/xuci2.json,
# strictly derived from MIT guanfu-wenyanwen-fanyi/SKILL.md + MIT fangkuai-wenyan/compare.json & texts_*.json.
EXTRA_7_XUCI_SPECS: List[Dict[str, Any]] = [
    {
        "char": "之",
        "pinyin": "zhī",
        "pos": "助词",
        "picture": "小草从大地上破土而出、向前生长，由此引申为“往、到”，后虚化为代词与结构助词",
        "benyi": "往、到……去",
        "senses": [
            {"gloss": "代词，他/她/它/他们", "pos": "代词", "pinyin": "zhī", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "虚化为代词", "grammar_tags": ["xuci_usage", "xuci_zhi"], "tip": "位于动词后作宾语，代指前文人、事、物", "examples": [("学而时习之，不亦说乎", "论语·学而", "学了之后按时温习它，不也很愉快吗"), ("作《师说》以贻之", "师说", "写这篇《师说》来赠送给他")]},
            {"gloss": "结构助词，的", "pos": "助词", "pinyin": "zhī", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "虚化为定语标志", "grammar_tags": ["xuci_usage", "xuci_zhi"], "tip": "用在定语与中心语之间，译作“的”", "examples": [("此则岳阳楼之大观也", "岳阳楼记", "这就是岳阳楼的雄伟景象"), ("蜀之鄙有二僧", "为学", "四川边境上有两个和尚")]},
            {"gloss": "取消句子独立性（不译）", "pos": "助词", "pinyin": "zhī", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "主谓间取消独立", "grammar_tags": ["xuci_usage", "xuci_zhi"], "tip": "夹在主语和谓语之间，使句子降格为短语，不译", "examples": [("师道之不传也久矣", "师说", "尊师学习的风尚不流传已经很久了")]},
            {"gloss": "宾语前置标志（不译）", "pos": "助词", "pinyin": "zhī", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "提宾语法标志", "grammar_tags": ["xuci_usage", "xuci_zhi", "binyu_qianzhi"], "tip": "夹在“宾语＋之＋动词”之间，标志宾语前置，不译", "examples": [("句读之不知，惑之不解", "师说", "不懂得断句，不能解决疑惑"), ("夫晋，何厌之有", "烛之武退秦师", "晋国，哪里有满足的时候呢")]},
            {"gloss": "动词，往、到……去", "pos": "动词", "pinyin": "zhī", "node_type": "root", "relation": "extension", "rel_label": "本义", "grammar_tags": ["xuci_usage", "xuci_zhi"], "tip": "后面直接跟地点名词时作实义动词“到、往”", "examples": [("辍耕之垄上", "陈涉世家", "停止耕作走到田埂上"), ("项伯乃夜驰之沛公军", "鸿门宴", "项伯于是连夜骑马赶到沛公的军营")]},
        ],
    },
    {
        "char": "则",
        "pinyin": "zé",
        "pos": "连词",
        "picture": "以刀刻鼎定法度，表示准则与规范，虚化为连接条件与结果的开关",
        "benyi": "准则、法度",
        "senses": [
            {"gloss": "就、那么（表承接）", "pos": "连词", "pinyin": "zé", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "虚化表承接", "grammar_tags": ["xuci_usage", "xuci_ze"], "tip": "前项是条件或动作，后项紧接着得出结果", "examples": [("故木受绳则直，金就砺则利", "劝学", "所以木材经墨线量过就笔直，金属在磨刀石上磨过就锋利")]},
            {"gloss": "却、反而（表转折）", "pos": "连词", "pinyin": "zé", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "虚化表转折", "grammar_tags": ["xuci_usage", "xuci_ze"], "tip": "前后语义相对或出乎意料时，译作“却、倒”", "examples": [("于其身也，则耻师焉", "师说", "对于他自己，却以从师学习为耻")]},
            {"gloss": "就是（表判断）", "pos": "副词", "pinyin": "zé", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "虚化表判断", "grammar_tags": ["xuci_usage", "xuci_ze", "panduanju"], "tip": "用在判断句主谓之间，相当于“就是、乃”", "examples": [("此则岳阳楼之大观也", "岳阳楼记", "这就是岳阳楼的雄伟景象")]},
            {"gloss": "如果、假若（表假设）", "pos": "连词", "pinyin": "zé", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "虚化表假设", "grammar_tags": ["xuci_usage", "xuci_ze"], "tip": "承接假设前提引出结果，可译“那么、如果”", "examples": [("入则无法家拂士，出则无敌国外患者，国恒亡", "生于忧患，死于安乐", "在国内如果没有守法度的大臣和辅佐君王的贤士，在国外如果没有势力地位相当的国家和外患，国家往往会灭亡")]},
        ],
    },
    {
        "char": "为",
        "pinyin": "wéi",
        "pos": "动词",
        "picture": "以手牵象劳作，本义为“做、作为”，虚化为判断、被动与介词",
        "benyi": "做、作为",
        "senses": [
            {"gloss": "做、干、修筑", "pos": "动词", "pinyin": "wéi", "node_type": "root", "relation": "extension", "rel_label": "本义", "grammar_tags": ["xuci_usage", "xuci_wei"], "tip": "读 wéi，作实义动词，按语境灵活译为“做、担任、修筑”", "examples": [("为坛而盟，祭以尉首", "陈涉世家", "筑起高台盟誓，用两尉的头祭祀"), ("冰，水为之，而寒于水", "劝学", "冰是水凝结而成的，却比水更寒冷")]},
            {"gloss": "是、成为（表判断）", "pos": "动词", "pinyin": "wéi", "node_type": "extended", "relation": "extension", "rel_label": "引申表判断", "grammar_tags": ["xuci_usage", "xuci_wei", "panduanju"], "tip": "读 wéi，连接主语和名词性谓语，译作“是、成为”", "examples": [("如今人方为刀俎，我为鱼肉", "鸿门宴", "如今人家正好比是菜刀和砧板，我们好比是鱼和肉")]},
            {"gloss": "被（表被动）", "pos": "介词", "pinyin": "wéi", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "虚化表被动", "grammar_tags": ["xuci_usage", "xuci_wei", "beidongju"], "tip": "读 wéi，常与“所”组成“为……所……”表被动", "examples": [("为国者无使为积威之所劫哉", "六国论", "治理国家的人不要被别人积久而成的威势所胁迫啊"), ("身死人手，为天下笑者，何也", "过秦论", "自己死在别人手里，被天下人耻笑，是什么原因呢")]},
            {"gloss": "替、给、因为（读wèi）", "pos": "介词", "pinyin": "wèi", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "破读作介词", "grammar_tags": ["xuci_usage", "xuci_wei"], "tip": "读 wèi，引出动作服务对象或原因，译作“替、给、因为”", "examples": [("不足为外人道也", "桃花源记", "不值得对外面的人说啊"), ("谁为大王为此计者", "鸿门宴", "是谁替大王出这个主意的")]},
        ],
    },
    {
        "char": "焉",
        "pinyin": "yān",
        "pos": "兼词",
        "picture": "本指一种黄色鸟类，借用作兼词“于此”、疑问代词及句末语气词",
        "benyi": "鸟名（借作兼词与语气词）",
        "senses": [
            {"gloss": "兼词，相当于“于此/于之”", "pos": "兼词", "pinyin": "yān", "node_type": "borrowed", "relation": "loan", "rel_label": "假借为兼词", "grammar_tags": ["xuci_usage", "xuci_yan"], "tip": "用在动词后，译作“在这里、在其中、从这里”", "examples": [("三人行，必有我师焉", "论语·述而", "几个人同行，其中必定有可以做我老师的人"), ("积土成山，风雨兴焉", "劝学", "堆积土石成为高山，风雨就从这里兴起")]},
            {"gloss": "哪里、怎么（疑问代词）", "pos": "代词", "pinyin": "yān", "node_type": "borrowed", "relation": "loan", "rel_label": "假借表疑问", "grammar_tags": ["xuci_usage", "xuci_yan"], "tip": "位于动词前，相当于“安、何”，多表反问", "examples": [("且焉置土石", "愚公移山", "况且往哪里放置挖出的土和石头呢"), ("焉用亡郑以陪邻", "烛之武退秦师", "为什么要灭掉郑国来给邻国增加土地呢")]},
            {"gloss": "句末语气词（不译/啊/呢）", "pos": "助词", "pinyin": "yān", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "虚化为语气词", "grammar_tags": ["xuci_usage", "xuci_yan"], "tip": "位于句末表陈述或感叹，常不译", "examples": [("寒暑易节，始一反焉", "愚公移山", "冬夏换季，才往返一次")]},
        ],
    },
    {
        "char": "者",
        "pinyin": "zhě",
        "pos": "助词",
        "picture": "用于指代人、事物或标示停顿的虚词，附着于词或短语之后",
        "benyi": "指代与停顿助词",
        "senses": [
            {"gloss": "……的人/事物（代词性助词）", "pos": "助词", "pinyin": "zhě", "node_type": "root", "relation": "extension", "rel_label": "核心用法", "grammar_tags": ["xuci_usage", "xuci_zhe"], "tip": "附于动词、形容词后组成名词性“者字短语”", "examples": [("假舆马者，非利足也，而致千里", "劝学", "借助车马的人，并非脚走得快，却能到达千里之外"), ("行者休于树", "醉翁亭记", "走路的人在树下休息")]},
            {"gloss": "用在主语后表提顿、判断（不译）", "pos": "助词", "pinyin": "zhě", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "判断句提顿标志", "grammar_tags": ["xuci_usage", "xuci_zhe", "panduanju"], "tip": "常与句末“也”呼应构成“……者，……也”判断句", "examples": [("廉颇者，赵之良将也", "廉颇蔺相如列传", "廉颇是赵国的优秀将领"), ("师者，所以传道受业解惑也", "师说", "老师，是用来传授道理、教授学业、解答疑惑的人")]},
            {"gloss": "定语后置标志（不译）", "pos": "助词", "pinyin": "zhě", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "定语后置标志", "grammar_tags": ["xuci_usage", "xuci_zhe", "dingyu_houzhi"], "tip": "用于“中心语＋定语＋者”结构末尾，翻译时将定语前置", "examples": [("客有吹洞箫者，倚歌而和之", "赤壁赋", "有位会吹洞箫的客人，按着歌声的节拍伴奏应和")]},
        ],
    },
    {
        "char": "也",
        "pinyin": "yě",
        "pos": "助词",
        "picture": "文言最核心的句末与句中语气助词，表判断、肯定、感叹或停顿",
        "benyi": "语气助词",
        "senses": [
            {"gloss": "用在句末表判断语气（不译）", "pos": "助词", "pinyin": "yě", "node_type": "root", "relation": "extension", "rel_label": "判断句标志", "grammar_tags": ["xuci_usage", "xuci_ye", "panduanju"], "tip": "常与“者”配合，构成典型判断句", "examples": [("此则岳阳楼之大观也", "岳阳楼记", "这就是岳阳楼的雄伟景象"), ("廉颇者，赵之良将也", "廉颇蔺相如列传", "廉颇是赵国的优秀将领")]},
            {"gloss": "用在句末表陈述或感叹（啊/呀）", "pos": "助词", "pinyin": "yě", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "陈述感叹语气", "grammar_tags": ["xuci_usage", "xuci_ye"], "tip": "舒缓语气或加强肯定、感叹", "examples": [("至于誓天断发，泣下沾襟，何其衰也", "五代史伶官传序", "以至于对天发誓、割断头发，眼泪沾湿衣襟，多么衰败啊")]},
            {"gloss": "用在句中表停顿舒缓（不译）", "pos": "助词", "pinyin": "yě", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "句中停顿", "grammar_tags": ["xuci_usage", "xuci_ye"], "tip": "位于主语或状语后引起下文，不译", "examples": [("师道之不传也久矣", "师说", "尊师学习的风尚不流传已经很久了")]},
        ],
    },
    {
        "char": "所",
        "pinyin": "suǒ",
        "pos": "助词",
        "picture": "从户斤声，本义为伐木之声，引申为处所，虚化为“所＋动词”结构助词",
        "benyi": "伐木声、处所",
        "senses": [
            {"gloss": "用在动词前，组成名词性短语（……的人/事物）", "pos": "助词", "pinyin": "suǒ", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "虚化为结构助词", "grammar_tags": ["xuci_usage", "xuci_suo"], "tip": "“所＋动词”相当于“……的（东西/人）”，如“所学”＝所学的东西", "examples": [("不如须臾之所学也", "劝学", "不如片刻学习所获得的知识多")]},
            {"gloss": "与“为”呼应构成“为……所……”表被动", "pos": "助词", "pinyin": "suǒ", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "固定被动标志", "grammar_tags": ["xuci_usage", "xuci_suo", "beidongju"], "tip": "“为＋施事＋所＋动词”译作“被……所……”", "examples": [("为国者无使为积威之所劫哉", "六国论", "治理国家的人不要被别人积久而成的威势所胁迫啊")]},
            {"gloss": "与“以”合用为“所以”（用来……的/……的原因）", "pos": "助词", "pinyin": "suǒ", "node_type": "grammaticalized", "relation": "grammaticalization", "rel_label": "凝固为固定结构", "grammar_tags": ["xuci_usage", "xuci_suo", "guding_jushi"], "tip": "先辨“所以”表凭据手段（用来……的）还是表原因（……的原因）", "examples": [("师者，所以传道受业解惑也", "师说", "老师，是用来传授道理、教授学业、解答疑惑的人")]},
            {"gloss": "处所、地方（名词）", "pos": "名词", "pinyin": "suǒ", "node_type": "extended", "relation": "extension", "rel_label": "引申为处所", "grammar_tags": ["xuci_usage", "xuci_suo"], "tip": "作名词时指地点、住处", "examples": [("某所，而母立于兹", "项脊轩志", "某个地方，你母亲曾站在这里")]},
        ],
    },
]

# Distractor pool grouped by POS for zero-collision extra_distractors fallback
POS_DISTRACTOR_POOL: Dict[str, List[str]] = {
    "名词": ["法度、规章", "兵卒、军队", "疆界、边邑", "财货、俸禄", "灾祸、忧患", "德行、节操", "时机、机遇", "器物、器械", "道路、途径", "名望、声誉", "亲属、宗族", "朝廷、官署"],
    "动词": ["考察、明察", "派遣、差遣", "归附、归属", "放弃、舍弃", "抵挡、抗拒", "治理、整顿", "估量、揣测", "靠近、接近", "拜见、谒见", "违背、背弃", "赠予、赠送", "逃亡、逃跑", "掌管、主持", "兴起、发动", "劝说、游说"],
    "形容词": ["浅陋、庸俗", "危急、危险", "繁盛、兴盛", "坚固、顽固", "宽厚、仁爱", "微弱、衰微", "稀少、罕见", "正直、公正", "困窘、穷困", "平素、向来"],
    "副词": ["将近、将要", "竟然、反而", "于是、就", "一向、向来", "多次、屡次", "大概、原来是", "终于、最终", "暗中、偷偷地", "全部、全都", "稍微、略微"],
    "介词": ["凭借、依靠", "因为、由于", "把、拿", "从、自", "比（表比较）", "被（表被动）", "替、给", "沿着、顺着", "在、到"],
    "连词": ["并且、而且", "却、但是", "如果、假若", "即使、虽然", "因而、所以", "于是、接着", "又、和（表并列）", "况且、再说"],
    "代词": ["什么、哪里", "怎么、为什么", "他/她/它", "谁、哪一个", "自己、自身", "这样、如此", "有的、有人", "你、你们"],
    "助词": ["结构助词，的", "取消句子独立性", "宾语前置标志", "定语后置标志", "判断句语气标志", "疑问语气（吗/呢）", "感叹语气（啊）", "已然陈述（了）"],
    "兼词": ["于此、在其中", "之于、之乎", "用来……的", "何不、为什么不"],
}


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def write_json_lf(path: Path, obj: Any) -> Tuple[str, int]:
    """Write UTF-8 JSON with LF line endings and no BOM; return (sha256, size_bytes)."""
    path.parent.mkdir(parents=True, exist_ok=True)
    text = json.dumps(obj, ensure_ascii=False, indent=2) + "\n"
    raw = text.encode("utf-8")
    path.write_bytes(raw)
    return sha256_bytes(raw), len(raw)


def ascii_pinyin_slug(text: str) -> str:
    """Return lowercase ASCII pinyin slug suitable for IDs (only [a-z0-9])."""
    parts = get_pinyin(text, style=Style.NORMAL, errors="ignore")
    raw = "".join(p[0] for p in parts if p)
    raw = raw.replace("ü", "v").replace("u:", "v")
    cleaned = re.sub(r"[^a-z0-9]+", "", raw.lower())
    return cleaned or "han"


def make_entry_id(char: str) -> str:
    slug = ascii_pinyin_slug(char)
    hexes = "_".join(f"{ord(c):04x}" for c in char)
    return f"e_{slug}_{hexes}"


def clean_source_work(raw_source: str) -> str:
    """Strip exam prefix and outer guillemets from source string."""
    s = (raw_source or "").strip()
    m = re.search(r"《([^》]+)》", s)
    if m:
        return m.group(1).strip()
    s = re.sub(r"^[（(][^）)]+[）)]\s*", "", s)
    return s.strip() or "古文选篇"


def infer_pos(gloss: str, default_pos: str = "动词", is_xuci: bool = False) -> str:
    g = gloss.strip()
    if is_xuci:
        if any(k in g for k in ["代词", "谁", "什么", "哪里", "为什么", "怎么", "你", "他", "它", "有的", "自己"]):
            return "代词"
        if any(k in g for k in ["兼词", "于此", "之于", "之乎"]):
            return "兼词"
        if any(k in g for k in ["介词", "凭借", "把", "拿", "用", "因为", "在", "从", "比", "被", "替", "给", "对"]):
            return "介词"
        if any(k in g for k in ["连词", "并列", "承接", "递进", "转折", "修饰", "因果", "假设", "即使", "虽然", "况且", "而且", "如果", "却", "于是", "所以"]):
            return "连词"
        if any(k in g for k in ["语气", "助词", "取消", "标志", "停顿", "的人", "不译"]):
            return "助词"
        if any(k in g for k in ["副词", "竟然", "终于", "将要", "大概", "才", "只", "就"]):
            return "副词"
        return default_pos
    if any(k in g for k in ["通'", "通“", "同“", "通\"", "假借"]):
        return "动词"
    if any(k in g for k in ["名词", "朝廷", "朝代", "军队", "兵器", "武器", "尺度", "法度", "计划", "缝隙", "被子", "头发", "学说", "说法", "国家", "边邑", "类", "辈", "早晨", "灾祸", "罪过", "原因", "缘故", "旧交", "道路", "道理", "德行", "处所", "地方", "书信", "文章", "书籍", "眼泪", "热水", "开水", "宗族", "家族", "盗贼", "奸人", "质地", "本质", "人质", "士兵", "步兵", "百姓", "众人", "奴仆", "官吏"]):
        return "名词"
    if any(k in g for k in ["形容词", "双层的", "浅陋", "庸俗", "危险", "危殆", "坚固", "顽固", "穷困", "稀少", "年轻", "年幼", "美好", "善良", "擅长", "微弱", "微小", "平素", "白色", "缓慢", "徐缓", "容易", "轻视", "独特", "孤独", "短小", "诚实", "真诚", "奇怪", "奇特", "单数", "多余"]):
        return "形容词"
    if any(k in g for k in ["副词", "再、又", "暗中", "间或", "恰好", "刚刚", "终于", "突然", "竟然", "才", "于是", "几乎", "大概", "本来", "一向", "向来", "全都", "全部", "都", "屡次", "多次", "很", "非常", "更加", "越发", "互相", "相互", "暗自", "私下", "只", "仅仅", "竟然", "曾经", "独自", "难道", "怎么", "大约"]):
        return "副词"
    if any(k in g for k in ["表被动", "介词", "趁着", "依靠", "沿着", "按照"]):
        return "介词"
    if any(k in g for k in ["如果", "假若", "即使", "虽然", "所以", "因此", "因为", "然而", "但是"]):
        return "连词"
    if any(k in g for k in ["代词", "谁", "哪一个", "什么", "为什么", "怎么", "哪里", "这", "此", "这样", "有的", "没有谁"]):
        return "代词"
    return default_pos


def infer_grammar_tags(char: str, gloss: str, cond: str = "", is_xuci: bool = False) -> List[str]:
    tags: List[str] = []
    combined = f"{gloss} {cond}"
    if any(k in combined for k in ["通'", "通“", "同“", "通\"", "通假"]):
        tags.append("tongjia")
    if "使动" in combined or gloss.startswith("使……"):
        tags.extend(["cilei_huoyong", "shidong"])
    if "意动" in combined or gloss.startswith("以……为") or gloss.startswith("认为"):
        tags.extend(["cilei_huoyong", "yidong"])
    if "名作动" in combined or "名词作动词" in combined:
        tags.extend(["cilei_huoyong", "ming_zuo_dong"])
    if "名作状" in combined or "名词作状语" in combined:
        tags.extend(["cilei_huoyong", "ming_zuo_zhuang"])
    if "被动" in combined:
        tags.append("beidongju")
    if "宾语前置" in combined or "提宾" in combined:
        tags.append("binyu_qianzhi")
    if "判断" in combined:
        tags.append("panduanju")
    if "定语后置" in combined:
        tags.append("dingyu_houzhi")
    if "古今异义" in combined:
        tags.append("gujin_yiyi")
    if is_xuci:
        tags.append("xuci_usage")
        slug = ascii_pinyin_slug(char)
        if slug:
            tags.append(f"xuci_{slug}")
    # Deduplicate preserving order
    seen = set()
    return [t for t in tags if not (t in seen or seen.add(t))]


def pick_sense_pinyin(char: str, card_pinyin: str, gloss: str, cond: str = "") -> str:
    """Resolve accurate Mainland Putonghua pinyin for a specific sense."""
    combined = f"{gloss} {cond}"
    # Check explicit "(读xxx)" hint in fangkuai condition/gloss
    m = re.search(r"读\s*([a-zāáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜ]+)", combined)
    if m:
        return m.group(1)

    # Known Mainland classical polyphone disambiguation table
    rules: Dict[str, List[Tuple[List[str], str]]] = {
        "度": [(["估计", "揣度", "估量", "揣测", "推测"], "duó")],
        "朝": [(["早晨", "清晨", "早上", "日", "旦"], "zhāo"), (["朝廷", "朝见", "朝拜", "朝代", "上朝", "朝会"], "cháo")],
        "说": [(["悦", "愉快", "高兴"], "yuè"), (["劝说", "游说"], "shuì")],
        "属": [(["嘱", "嘱托", "托付", "连接", "连续", "撰写", "劝酒", "致意"], "zhǔ"), (["类", "辈", "隶属", "归属", "属下"], "shǔ")],
        "间": [(["暗中", "抄小路", "离间", "间隔", "错落", "间或", "参与", "夹杂"], "jiàn"), (["缝隙", "空隙", "中间", "其间"], "jiān")],
        "见": [(["现", "出现", "显露"], "xiàn")],
        "被": [(["披", "穿"], "pī")],
        "亡": [(["无", "没有"], "wú")],
        "内": [(["纳", "接纳", "放入"], "nà")],
        "知": [(["智", "智慧", "明智"], "zhì")],
        "要": [(["邀", "邀请"], "yāo")],
        "卒": [(["猝", "突然", "仓促"], "cù")],
        "数": [(["屡次", "多次", "频繁"], "shuò"), (["细密"], "cù"), (["计算", "列举", "责备", "数落"], "shǔ"), (["数目", "几", "命运", "规律"], "shù")],
        "恶": [(["厌恶", "讨厌", "憎恨", "忌妒"], "wù"), (["哪里", "怎么", "何"], "wū"), (["坏", "凶恶", "丑陋"], "è")],
        "胜": [(["尽", "完", "承受", "禁得起"], "shēng")],
        "相": [(["辅助", "辅佐", "宰相", "观察", "相貌", "礼仪"], "xiàng")],
        "与": [(["参与", "参加"], "yù"), (["欤", "语气", "吗", "呢"], "yú")],
        "为": [(["替", "给", "因为", "为了", "向", "对"], "wèi")],
        "识": [(["志", "记住", "记号", "标记"], "zhì")],
        "遗": [(["赠送", "给予"], "wèi")],
        "少": [(["年轻", "年幼", "少年"], "shào")],
        "乘": [(["辆", "兵车", "四马"], "shèng")],
        "当": [(["当作", "适合", "恰当", "判罪", "抵押"], "dàng")],
        "行": [(["行列", "队伍", "排行", "辈分"], "háng")],
        "从": [(["合纵", "纵", "随从", "堂房"], "zòng")],
        "奇": [(["单数", "零头", "命运不好"], "jī")],
        "率": [(["比率", "标准", "规格"], "lǜ")],
        "汤": [(["浩大", "水流"], "shāng")],
        "王": [(["称王", "统一天下", "行王道"], "wàng")],
        "曾": [(["增", "增加"], "zēng"), (["竟然", "连……都"], "zēng")],
        "发": [(["头发", "毛发"], "fà")],
        "解": [(["押送", "解送"], "jiè")],
    }
    for keywords, py in rules.get(char, []):
        if any(kw in combined for kw in keywords):
            return py

    # Default: first pinyin from card_pinyin, or pypinyin fallback
    first = re.split(r"[,，/、\s]+", (card_pinyin or "").strip())[0]
    if first:
        return first
    py_list = get_pinyin(char, style=Style.TONE, errors="ignore")
    return py_list[0][0] if py_list and py_list[0] else "zh"


def make_extra_distractors(pos: str, entry_glosses: Set[str], seed_str: str, count: int = 3) -> List[str]:
    """Deterministically pick non-colliding distractors for a sense."""
    pool = POS_DISTRACTOR_POOL.get(pos, POS_DISTRACTOR_POOL["动词"]) + POS_DISTRACTOR_POOL["动词"] + POS_DISTRACTOR_POOL["名词"]
    # Normalize existing entry glosses into tokens to avoid any exact or substring collision
    norm_tokens: Set[str] = set()
    for g in entry_glosses:
        for tok in re.split(r"[、，,；;（）()/\s]+", g):
            if len(tok) >= 1:
                norm_tokens.add(tok)

    h = int(hashlib.md5(seed_str.encode("utf-8")).hexdigest()[:8], 16)
    n = len(pool)
    picked: List[str] = []
    for i in range(n):
        cand = pool[(h + i * 3) % n]
        if cand in picked:
            continue
        cand_toks = [t for t in re.split(r"[、，,；;（）()/\s]+", cand) if t]
        # Zero collision check against ALL senses of the same entry
        collides = False
        for eg in entry_glosses:
            if cand == eg or cand in eg or eg in cand:
                collides = True
                break
        if not collides:
            for ct in cand_toks:
                if ct in norm_tokens:
                    collides = True
                    break
        if not collides:
            picked.append(cand)
            if len(picked) >= count:
                break
    return picked


class PronunciationEngine:
    """Applies mainland_pronunciation_overrides.json to compute context_pinyin & tts_text."""

    def __init__(self, overrides_path: Path = OVERRIDES_MAINLAND) -> None:
        raw = json.loads(overrides_path.read_text(encoding="utf-8"))
        self.guards: List[Dict[str, Any]] = raw.get("taiwan_vs_mainland_guards", [])
        self.rules: List[Dict[str, Any]] = raw.get("tongjia_and_podu_rules", [])
        self._rules_by_char_py: Dict[Tuple[str, str], Dict[str, Any]] = {}
        for r in self.rules:
            self._rules_by_char_py[(r["char"], r["pinyin"])] = r

    def annotate(
        self,
        text: str,
        target_span: Optional[List[int]] = None,
        target_char: Optional[str] = None,
        target_pinyin: Optional[str] = None,
        target_note: str = "",
        target_grammar_tags: Optional[List[str]] = None,
    ) -> Tuple[List[Dict[str, Any]], str]:
        """Compute selective context_pinyin[] and spoken tts_text."""
        chars = list(text)
        tts_chars = list(text)
        cp_map: Dict[int, Dict[str, Any]] = {}
        # Same-reading tongjia chars where modern default pronunciation already matches rule.pinyin
        same_reading_tongjia_chars = {"倍", "反", "距", "衡"}

        # 1. Apply Taiwan vs Mainland pronunciation guards
        for g in self.guards:
            pat = g["pattern"]
            for m in re.finditer(pat, text):
                start = m.start()
                matched = m.group(0)
                g_char = g["char"]
                pos_in_match = matched.find(g_char)
                if pos_in_match < 0:
                    continue
                abs_idx = start + pos_in_match
                pinyins = g["mainland_pinyin"].split()
                tts_rep = g.get("tts_replace")
                for offset, ch in enumerate(g_char):
                    idx = abs_idx + offset
                    if idx < len(chars) and chars[idx] == ch:
                        py = pinyins[offset] if offset < len(pinyins) else pinyins[0]
                        cp_map[idx] = {
                            "index": idx,
                            "char": ch,
                            "pinyin": py,
                            "note": g.get("note", "统编版教材审定读音"),
                        }
                        if tts_rep and offset < len(tts_rep):
                            tts_chars[idx] = tts_rep[offset]

        # 2. Apply explicit example-matched tongjia_and_podu_rules
        for r in self.rules:
            r_char = r["char"]
            r_py = r["pinyin"]
            r_sub = r["tts_sub"]
            r_note = "、".join(r.get("trigger_tags", [])) or "文言破读/通假音"
            for ex in r.get("examples", []):
                ex_pos = text.find(ex)
                if ex_pos >= 0:
                    if (
                        target_span is not None
                        and target_span[0] >= ex_pos
                        and target_span[1] <= ex_pos + len(ex)
                        and text[target_span[0]:target_span[1]] == r_char
                    ):
                        idx = target_span[0]
                    else:
                        rel = ex.rfind(r_char) if ex.count(r_char) > 1 else ex.find(r_char)
                        if rel < 0:
                            continue
                        idx = ex_pos + rel
                    if idx not in cp_map and idx < len(chars) and chars[idx] == r_char:
                        cp_map[idx] = {
                            "index": idx,
                            "char": r_char,
                            "pinyin": r_py,
                            "note": r_note,
                        }
                        tts_chars[idx] = r_sub

        # 3. Apply sense-level target_span rule if target_pinyin matches a genuine podu/tongjia rule
        if target_span is not None and target_char and target_pinyin and len(target_char) == 1:
            t_idx = target_span[0]
            rule = self._rules_by_char_py.get((target_char, target_pinyin))
            if rule and t_idx < len(chars) and chars[t_idx] == target_char and t_idx not in cp_map:
                is_tongjia_only = all(t.startswith("tongjia:") for t in rule.get("trigger_tags", []))
                has_tongjia_ctx = (
                    "tongjia" in (target_grammar_tags or [])
                    or any(k in target_note for k in ("通'", "通“", "同“", "通\""))
                )
                # Avoid firing same-reading tongjia (e.g. 倍/反/距/衡) on non-tongjia senses
                if (target_char in same_reading_tongjia_chars or is_tongjia_only) and not has_tongjia_ctx:
                    rule = None
                if rule:
                    cp_map[t_idx] = {
                        "index": t_idx,
                        "char": target_char,
                        "pinyin": rule["pinyin"],
                        "note": target_note or ("、".join(rule.get("trigger_tags", [])) or "文言破读/通假音"),
                    }
                    tts_chars[t_idx] = rule["tts_sub"]

        context_pinyin = [cp_map[i] for i in sorted(cp_map.keys())]
        tts_text = "".join(tts_chars)
        return context_pinyin, tts_text


def load_junior_titles() -> Set[str]:
    """Read ONLY the title strings from junior-middle-school-poetry (no CC-BY-SA content copied)."""
    titles = set(JUNIOR_TONGBIAN_WORKS)
    if JUNIOR_POETRY_JSON.exists():
        data = json.loads(JUNIOR_POETRY_JSON.read_text(encoding="utf-8"))
        for item in data:
            if isinstance(item, dict) and item.get("title"):
                t = str(item["title"]).strip()
                t = re.sub(r"（[^）]+）$", "", t).strip()
                if t:
                    titles.add(t)
    return titles


def parse_markdown_table(md_text: str, heading_prefix: str) -> List[List[str]]:
    """Extract markdown table rows under a given heading."""
    lines = md_text.splitlines()
    in_section = False
    rows: List[List[str]] = []
    for line in lines:
        if line.startswith("### "):
            if in_section:
                break
            if heading_prefix in line:
                in_section = True
                continue
        if not in_section:
            continue
        s = line.strip()
        if s.startswith("|") and s.endswith("|"):
            cells = [c.strip() for c in s.strip("|").split("|")]
            # Skip separator rows like :-- | :--
            if all(re.fullmatch(r"[:\-\s]+", c) for c in cells):
                continue
            rows.append(cells)
    # First row is header
    return rows[1:] if len(rows) > 1 else []


def extract_sentence_containing(paragraph: str, local_pos: int, surface_len: int) -> Tuple[str, int]:
    """Extract a clean classical sentence surrounding local_pos inside paragraph.

    Returns (sentence_text, offset_in_sentence).
    """
    # Sentence delimiters: 。！？；\n
    delims = set("。！？；\n")
    left = local_pos
    while left > 0 and paragraph[left - 1] not in delims:
        left -= 1
    right = local_pos + surface_len
    while right < len(paragraph) and paragraph[right] not in delims:
        right += 1
    if right < len(paragraph) and paragraph[right] in "。！？":
        right += 1
    # Trim leading quotes/spaces carefully while adjusting offset
    while left < local_pos and paragraph[left] in ' \t\r\n"“”\'‘’：:':
        left += 1
    sent = paragraph[left:right].strip()
    # Recompute exact offset if trailing whitespace trimmed
    offset = local_pos - left
    # Trim unmatched leading/trailing quotes
    while sent.startswith(('"', "“", "'", "‘")) and offset > 0:
        sent = sent[1:]
        offset -= 1
    while sent.endswith(('"', "”", "'", "’")) and len(sent) > offset + surface_len:
        sent = sent[:-1]
    return sent, offset


def split_passage_paragraphs(text_item: Dict[str, Any]) -> List[Tuple[str, str, int]]:
    """Split passage content & translation into aligned (para_text, para_trans, char_start_in_content)."""
    content = text_item["content"]
    translation = (text_item.get("translation") or "").strip()
    tid = text_item["id"]

    # Record exact global start offsets of each non-empty paragraph in content
    c_paras: List[Tuple[str, int]] = []
    pos = 0
    for block in content.split("\n\n"):
        if block.strip():
            # Preserve exact block text so global position arithmetic is exact
            c_paras.append((block, pos))
        pos += len(block) + 2

    t_paras = [p.strip() for p in translation.split("\n\n") if p.strip()]

    # Handle the two known paragraph alignment differences in fangkuai-wenyan cleanly
    if tid == "text_shizuo" and len(c_paras) == 20 and len(t_paras) == 21:
        # t_paras[3] ("孔子（对他）微微一笑。") belongs at end of t_paras[2] ("夫子哂之。")
        t_paras = t_paras[:2] + [t_paras[2] + t_paras[3]] + t_paras[4:]
    elif tid == "text_qihuan" and len(c_paras) == 38 and len(t_paras) == 37:
        # Last paragraph of translation covers both c_paras[36] and c_paras[37]; split cleanly at "大王如果想"
        last = t_paras[-1]
        split_idx = last.find("大王如果想")
        if split_idx > 0:
            t_paras = t_paras[:-1] + [last[:split_idx].strip(), last[split_idx:].strip()]
        else:
            t_paras.append(last)

    aligned: List[Tuple[str, str, int]] = []
    for i, (cp_text, cp_start) in enumerate(c_paras):
        if i < len(t_paras):
            tp = t_paras[i]
        elif t_paras:
            tp = t_paras[-1]
        else:
            tp = "（译文待补）"
        aligned.append((cp_text, tp, cp_start))
    return aligned


def build_all() -> Dict[str, Any]:
    built_at = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    shuowen = ShuowenIndex()
    seal_ex = SealExtractor(shuowen=shuowen)
    pron_engine = PronunciationEngine()
    junior_titles = load_junior_titles()
    locked = json.loads(LOCKED_OVERRIDES.read_text(encoding="utf-8"))

    # Load AGY-enriched batches (lower priority than locked_overrides.json)
    enriched_entries: Dict[str, Dict[str, Any]] = {}
    enriched_sentences: Dict[str, Dict[str, Any]] = {}
    enriched_dropped_sentences: Set[str] = {"sent_cheng_4e58_01_003"}
    enriched_dir = PIPELINE_DIR / "work" / "enriched"
    if enriched_dir.exists():
        for bpath in sorted(enriched_dir.glob("batch_*.json")):
            bdata = json.loads(bpath.read_text(encoding="utf-8"))
            for eobj in bdata.get("entries", []):
                enriched_entries[eobj["entry_id"]] = eobj
            for sobj in bdata.get("sentences", []):
                enriched_sentences[sobj["sentence_id"]] = sobj

    # ------------------------------------------------------------------
    # 1. Load fangkuai-wenyan cards (129 shici + 18 xuci + 3 compare)
    # ------------------------------------------------------------------
    shici_cards: List[Dict[str, Any]] = []
    for fp in sorted(glob.glob(str(FANGKUAI_ASSETS / "cards" / "shici_*.json"))):
        shici_cards.extend(json.loads(Path(fp).read_text(encoding="utf-8")))
    xuci_cards: List[Dict[str, Any]] = []
    for fn in ("xuci.json", "xuci2.json"):
        xuci_cards.extend(json.loads((FANGKUAI_ASSETS / "cards" / fn).read_text(encoding="utf-8")))
    compare_cards: List[Dict[str, Any]] = json.loads(
        (FANGKUAI_ASSETS / "cards" / "compare.json").read_text(encoding="utf-8")
    )

    shici_by_char: Dict[str, Dict[str, Any]] = {c["char"]: c for c in shici_cards}
    xuci_by_char: Dict[str, Dict[str, Any]] = {c["char"]: c for c in xuci_cards}
    extra7_by_char: Dict[str, Dict[str, Any]] = {c["char"]: c for c in EXTRA_7_XUCI_SPECS}

    # Load all 5 Senior High textbook files to map work -> volume and enrich sentences/passages
    hs_texts_by_vol: Dict[str, List[Dict[str, Any]]] = {}
    work_to_hs_vol: Dict[str, str] = {}
    for vol_cfg in HS_VOLUMES:
        texts = json.loads((FANGKUAI_ASSETS / "texts" / vol_cfg["file"]).read_text(encoding="utf-8"))
        hs_texts_by_vol[vol_cfg["volume"]] = texts
        for t in texts:
            work_to_hs_vol[t["title"].strip()] = vol_cfg["volume"]

    # Deterministic ordered list of all 147 unique characters:
    # 129 shici first, then remaining fangkuai xuci, then remaining 7 official Gaokao 18 xuci
    ordered_chars: List[str] = []
    for ch in [c["char"] for c in shici_cards] + [c["char"] for c in xuci_cards] + [c["char"] for c in EXTRA_7_XUCI_SPECS]:
        if ch not in ordered_chars:
            ordered_chars.append(ch)
    assert len(ordered_chars) == 147, f"Expected 147 unique core chars, got {len(ordered_chars)}"

    # Track extracted seal glyphs across all entries
    glyphs_seal_map: Dict[str, Dict[str, Any]] = {}
    seal_extracted_branches = 0
    seal_total_branches = 0

    def register_seal(char: str, trad_form: str) -> Optional[str]:
        nonlocal seal_extracted_branches, seal_total_branches
        seal_total_branches += 1
        key = f"U+{ord(trad_form):04X}"
        if key in glyphs_seal_map:
            seal_extracted_branches += 1
            return key
        g = seal_ex.extract_glyph(char, trad_form=trad_form)
        if g:
            glyphs_seal_map[g["glyph_key"]] = {
                "char": g["char"],
                "trad_form": g["trad_form"],
                "path_d": g["path_d"],
                "unicode_seal": g["unicode_seal"],
            }
            seal_extracted_branches += 1
            return g["glyph_key"]
        return None

    # ------------------------------------------------------------------
    # 2. Compile Core Entries (147) & Candidate Sentences
    # ------------------------------------------------------------------
    entries: List[Dict[str, Any]] = []
    entries_by_char: Dict[str, Dict[str, Any]] = {}
    sentences: List[Dict[str, Any]] = []
    seen_sent_keys: Set[Tuple[str, str, str]] = set()
    sent_counters: Dict[str, int] = {}

    def add_sentence(
        entry_id: str,
        sense_id: str,
        char: str,
        sense_pinyin: str,
        sense_gloss: str,
        text: str,
        translation: str,
        source_work: str,
        explicit_pos: Optional[int] = None,
        extra_grammar_tags: Optional[List[str]] = None,
        extra_stage_tags: Optional[List[str]] = None,
        textbook_volume: Optional[str] = None,
    ) -> Optional[str]:
        cleaned_text = text.strip()
        if len(cleaned_text) < 2:
            return None
        key = (entry_id, sense_id, cleaned_text)
        if key in seen_sent_keys:
            return None

        # Locate exact target_span [start, end)
        if explicit_pos is not None and 0 <= explicit_pos and explicit_pos + len(char) <= len(cleaned_text) and cleaned_text[explicit_pos:explicit_pos + len(char)] == char:
            start = explicit_pos
        else:
            start = cleaned_text.find(char)
        if start < 0:
            return None
        target_span = [start, start + len(char)]

        work = clean_source_work(source_work)
        vol = textbook_volume or work_to_hs_vol.get(work)
        is_junior_work = (work in junior_titles) or any(work.startswith(jt + "·") for jt in junior_titles)
        is_tb = bool(vol or is_junior_work)

        stags: List[str] = []
        if is_junior_work or char in ZHONGKAO_CORE_CHARS:
            stags.extend(["junior", "junior_core"])
            if is_junior_work:
                stags.append("zhongkao_core")
        stags.append("senior")
        if char in shici_by_char:
            stags.append("gaokao_120")
        if char in GAOKAO_18_XUCI:
            stags.append("xuci_18")
        if vol:
            stags.append(vol)
        if extra_stage_tags:
            stags.extend(extra_stage_tags)
        seen_st = set()
        stags = [x for x in stags if not (x in seen_st or seen_st.add(x))]

        gtags = list(extra_grammar_tags or [])
        seen_gt = set()
        gtags = [x for x in gtags if not (x in seen_gt or seen_gt.add(x))]

        ctx_py, tts_text = pron_engine.annotate(
            cleaned_text,
            target_span=target_span,
            target_char=char,
            target_pinyin=sense_pinyin,
            target_note=sense_gloss[:20],
            target_grammar_tags=gtags,
        )

        # Build deterministic sentence_id: sent_<sense_slug>_<001..>
        sense_slug = sense_id[2:] if sense_id.startswith("s_") else sense_id
        cnt = sent_counters.get(sense_id, 0) + 1
        sent_counters[sense_id] = cnt
        sent_id = f"sent_{sense_slug}_{cnt:03d}"

        sent_obj = {
            "sentence_id": sent_id,
            "entry_id": entry_id,
            "sense_id": sense_id,
            "text": cleaned_text,
            "target_span": target_span,
            "translation": (translation or f"（{char}：{sense_gloss}）").strip(),
            "source": {
                "work": work,
                "author": None,
                "dynasty": None,
                "textbook_volume": vol,
                "is_textbook": is_tb,
            },
            "stage_tags": stags,
            "grammar_tags": gtags,
            "context_pinyin": ctx_py,
            "tts_text": tts_text,
            "audio_key": sent_id,
            "verified": True,
        }
        if sent_id in enriched_dropped_sentences and sent_id not in locked.get("sentences", {}):
            return None
        if sent_id in enriched_sentences:
            sent_obj.update(enriched_sentences[sent_id])
        # Apply locked override if present
        if sent_id in locked.get("sentences", {}):
            sent_obj.update(locked["sentences"][sent_id])

        seen_sent_keys.add(key)
        sentences.append(sent_obj)
        return sent_id

    for ch in ordered_chars:
        entry_id = make_entry_id(ch)
        slug = entry_id[2:]  # <pinyin>_<hex>
        sc = shici_by_char.get(ch)
        xc = xuci_by_char.get(ch)
        e7 = extra7_by_char.get(ch)

        is_official_xuci = ch in GAOKAO_18_XUCI
        is_shici = sc is not None
        is_xuci_any = (xc is not None) or is_official_xuci
        category = "xuci" if (is_official_xuci or (is_xuci_any and not is_shici)) else "shici"

        # Entry-level stage_tags & wordbook_ids
        entry_stages: List[str] = []
        wb_ids: List[str] = []
        if ch in ZHONGKAO_CORE_CHARS:
            entry_stages.extend(["junior", "junior_core", "zhongkao_core"])
            wb_ids.append("wb_zk_highfreq")
        entry_stages.extend(["senior", "senior_core"])
        if is_shici:
            entry_stages.append("gaokao_120")
            wb_ids.append("wb_gk_120_shici")
        if is_xuci_any:
            entry_stages.append("xuci_18")
            wb_ids.append("wb_gk_18_xuci")
            wb_ids.append("wb_grammar_special")
        # Deduplicate preserving order
        seen_es = set()
        entry_stages = [x for x in entry_stages if not (x in seen_es or seen_es.add(x))]
        seen_wb = set()
        wb_ids = [x for x in wb_ids if not (x in seen_wb or seen_wb.add(x))]

        # Determine trad_form branch(es)
        default_trad = CANONICAL_TRAD_OVERRIDE.get(ch, CC_S2T.convert(ch))
        if ch == "发":
            branch_specs = [
                ("發", "射箭（发射）", sc["picture"] if sc else "拉开弓弦把箭射出去"),
                ("髮", "头发", "头上生长的毛发（繁作“髮”，与发射之“發”本为两字）"),
            ]
        elif ch == "复":
            branch_specs = [
                ("復", "返回（沿原路走回去）", sc["picture"] if sc else "沿着原来的道路返回往复"),
                ("複", "双层的（有夹里的衣服）", "衣旁加复，指带夹层的双层衣服，引申为重复、繁复"),
            ]
        else:
            benyi_txt = (sc["benyi"] if sc else (e7["benyi"] if e7 else (xc["coreFunction"] if xc else ch)))
            pic_txt = (sc["picture"] if sc else (xc["picture"] if xc else (e7["picture"] if e7 else benyi_txt)))
            branch_specs = [(default_trad, benyi_txt, pic_txt)]

        # Collect raw senses grouped by trad_form
        # Each raw sense: dict(trad_form, gloss, pos, pinyin, tip, grammar_tags, node_type, relation, rel_label, examples)
        raw_senses: List[Dict[str, Any]] = []
        seen_gloss_norm: Set[str] = set()

        def register_raw_sense(item: Dict[str, Any]) -> None:
            norm = re.sub(r"[、，,；;（）()/\s]+", "", item["gloss"])
            if norm in seen_gloss_norm:
                # Merge examples into existing sense
                for ex_s in raw_senses:
                    if re.sub(r"[、，,；;（）()/\s]+", "", ex_s["gloss"]) == norm:
                        ex_s["examples"].extend(item["examples"])
                        return
            seen_gloss_norm.add(norm)
            raw_senses.append(item)

        # (a) Shici senses from fangkuai chain + examples
        if sc:
            chain_by_to: Dict[str, Dict[str, Any]] = {}
            for step in sc.get("chain", []):
                chain_by_to[step["to"].strip()] = step

            ex_by_yx: Dict[str, List[Dict[str, Any]]] = {}
            for ex in sc.get("examples", []):
                yx = ex["yixiang"].strip()
                ex_by_yx.setdefault(yx, []).append(ex)

            # Ordered unique yixiang: chain order first, then any extra example yixiang
            yx_order: List[str] = []
            for step in sc.get("chain", []):
                to_g = step["to"].strip()
                if to_g not in yx_order:
                    yx_order.append(to_g)
            for ex in sc.get("examples", []):
                yx = ex["yixiang"].strip()
                if yx not in yx_order:
                    yx_order.append(yx)

            for idx_yx, yx in enumerate(yx_order):
                step = chain_by_to.get(yx, {})
                cond = step.get("condition", "")
                tf = default_trad
                if ch == "复" and ("双层" in yx or "夹层" in cond or "重复" in yx):
                    tf = "複"
                py = pick_sense_pinyin(ch, sc.get("pinyin", ""), yx, cond)
                pos = infer_pos(yx, default_pos="动词", is_xuci=False)
                gtags = infer_grammar_tags(ch, yx, cond, is_xuci=False)
                is_loan = "tongjia" in gtags
                is_root = (idx_yx == 0 and tf == default_trad and not is_loan)
                node_type = "borrowed" if is_loan else ("root" if is_root else "extended")
                relation = "loan" if is_loan else ("causative" if "shidong" in gtags else "extension")
                rel_label = "通假" if is_loan else ("本义" if is_root else ("使动" if "shidong" in gtags else "引申"))
                tip = cond or sc.get("mnemonic", "") or f"结合语境辨析“{ch}”作“{yx}”讲"
                exs = [
                    (e["sentence"], e.get("source", ""), e.get("translation", ""))
                    for e in ex_by_yx.get(yx, [])
                ]
                register_raw_sense({
                    "trad_form": tf,
                    "gloss": yx,
                    "pos": pos,
                    "pinyin": py,
                    "tip": tip,
                    "grammar_tags": gtags,
                    "node_type": node_type,
                    "relation": relation,
                    "rel_label": rel_label,
                    "examples": exs,
                })

            # Add textbook-verified 髮 branch sense for 发
            if ch == "发":
                register_raw_sense({
                    "trad_form": "髮",
                    "gloss": "头发",
                    "pos": "名词",
                    "pinyin": "fà",
                    "tip": "繁作“髮”，与发射之“發”来源不同，如“誓天断发”“被发行吟”",
                    "grammar_tags": [],
                    "node_type": "root",
                    "relation": "extension",
                    "rel_label": "本义",
                    "examples": [
                        ("至于誓天断发，泣下沾襟，何其衰也", "五代史伶官传序", "以至于对天发誓、割断头发，眼泪沾湿衣襟，多么衰败啊"),
                        ("屈原至于江滨，被发行吟泽畔", "屈原列传", "屈原来到江边，披散着头发在水泽边一面走一面吟咏"),
                    ],
                })

        # (b) Xuci senses from fangkuai judgeFlow
        if xc:
            default_xpos = xc.get("category", "连词")
            for step in xc.get("judgeFlow", []):
                rel_name = step.get("relation", "").strip()
                tr_short = step.get("translation", "").strip()
                cond = step.get("condition", "").strip()
                gloss = f"{tr_short}（{rel_name}）" if (rel_name and rel_name not in tr_short and len(tr_short) <= 10) else (tr_short or rel_name)
                if len(gloss) > 18:
                    gloss = tr_short[:16] if tr_short else rel_name[:16]
                py = pick_sense_pinyin(ch, xc.get("pinyin", ""), gloss, cond)
                pos = infer_pos(gloss, default_pos=default_xpos, is_xuci=True)
                gtags = infer_grammar_tags(ch, gloss, cond, is_xuci=True)
                exs = []
                if step.get("example"):
                    exs.append((step["example"], step.get("source", ""), step.get("translationFull", "")))
                register_raw_sense({
                    "trad_form": default_trad,
                    "gloss": gloss,
                    "pos": pos,
                    "pinyin": py,
                    "tip": cond or xc.get("mnemonic", ""),
                    "grammar_tags": gtags,
                    "node_type": "grammaticalized",
                    "relation": "grammaticalization",
                    "rel_label": rel_name or "虚化",
                    "examples": exs,
                })

        # (c) Extra 7 official Gaokao Xuci senses
        if e7:
            for sp in e7["senses"]:
                register_raw_sense({
                    "trad_form": default_trad,
                    "gloss": sp["gloss"],
                    "pos": sp["pos"],
                    "pinyin": sp["pinyin"],
                    "tip": sp["tip"],
                    "grammar_tags": list(sp["grammar_tags"]),
                    "node_type": sp["node_type"],
                    "relation": sp["relation"],
                    "rel_label": sp["rel_label"],
                    "examples": list(sp["examples"]),
                })

        # Build etymology_branches & final senses
        entry_all_glosses = {rs["gloss"] for rs in raw_senses}
        etymology_branches: List[Dict[str, Any]] = []
        final_senses: List[Dict[str, Any]] = []
        sense_seq = 0
        primary_sw = shuowen.lookup(ch, trad_form=branch_specs[0][0])

        for b_idx, (tf, benyi_txt, pic_txt) in enumerate(branch_specs):
            branch_id = f"b_{slug}_{ord(tf):04x}"
            seal_key = register_seal(ch, tf)
            sw_rec = shuowen.lookup(ch, trad_form=tf)
            sw_raw = (sw_rec["explanation"] if sw_rec else "") or ""
            sw_plain = f"本义为“{benyi_txt}”。{pic_txt}" if pic_txt and pic_txt not in benyi_txt else f"本义为“{benyi_txt}”。"

            branch_raw_senses = [rs for rs in raw_senses if rs["trad_form"] == tf]
            # Construct sense objects for this branch
            branch_sense_objs: List[Tuple[Dict[str, Any], Dict[str, Any]]] = []
            for rs in branch_raw_senses:
                sense_seq += 1
                sense_id = f"s_{slug}_{sense_seq:02d}"
                distractors = make_extra_distractors(rs["pos"], entry_all_glosses, f"{sense_id}:{rs['gloss']}", count=3)
                sense_obj = {
                    "sense_id": sense_id,
                    "branch_id": branch_id,
                    "trad_form": tf,
                    "pinyin": rs["pinyin"],
                    "pos": rs["pos"],
                    "gloss": rs["gloss"],
                    "textbook_gloss_align": rs["gloss"],
                    "stage_tags": list(entry_stages),
                    "grammar_tags": rs["grammar_tags"],
                    "mnemonic_tip": rs["tip"][:120] if rs["tip"] else f"结合语境识记“{ch}”作“{rs['gloss']}”",
                    "extra_distractors": distractors,
                    "conflict_group": None,
                    "verified": True,
                }
                final_senses.append(sense_obj)
                branch_sense_objs.append((sense_obj, rs))

                # Emit sentences for this sense
                for ex_text, ex_src, ex_trans in rs["examples"]:
                    add_sentence(
                        entry_id=entry_id,
                        sense_id=sense_id,
                        char=ch,
                        sense_pinyin=rs["pinyin"],
                        sense_gloss=rs["gloss"],
                        text=ex_text,
                        translation=ex_trans,
                        source_work=ex_src,
                        extra_grammar_tags=rs["grammar_tags"],
                    )

            # Build deterministic acyclic DAG sense_graph for this branch
            nodes: List[Dict[str, Any]] = []
            edges: List[Dict[str, Any]] = []
            root_sense_obj = next((so for so, rs in branch_sense_objs if rs["node_type"] == "root"), None)
            root_label = (root_sense_obj["gloss"] if root_sense_obj else re.split(r"[（(、，,]", benyi_txt)[0].strip())[:10] or benyi_txt[:8]
            nodes.append({
                "id": "n0",
                "label": root_label,
                "sense_id": root_sense_obj["sense_id"] if root_sense_obj else None,
                "node_type": "root",
                "tier": 0,
            })

            node_idx = 0
            tier1_ids: List[str] = []
            for so, rs in branch_sense_objs:
                if root_sense_obj and so["sense_id"] == root_sense_obj["sense_id"]:
                    continue
                node_idx += 1
                nid = f"n{node_idx}"
                # Put first 4 non-root senses at tier 1, rest at tier 2 branching off tier 1 (or n0)
                if node_idx <= 4 or rs["node_type"] == "borrowed":
                    tier = 1
                    parent_id = "n0"
                    tier1_ids.append(nid)
                else:
                    tier = 2
                    parent_id = tier1_ids[(node_idx - 5) % len(tier1_ids)] if tier1_ids else "n0"
                ntype = rs["node_type"] if rs["node_type"] in ("extended", "borrowed", "grammaticalized") else "extended"
                nodes.append({
                    "id": nid,
                    "label": so["gloss"][:12],
                    "sense_id": so["sense_id"],
                    "node_type": ntype,
                    "tier": tier,
                })
                edges.append({
                    "from": parent_id,
                    "to": nid,
                    "relation": rs["relation"],
                    "label": rs["rel_label"][:8],
                })

            gloss_preview = "、".join(so["gloss"] for so, _ in branch_sense_objs[:5])
            ext_summary = f"“{tf}”由本义“{benyi_txt}”出发，引申或虚化出{gloss_preview}等核心义项。"

            etymology_branches.append({
                "branch_id": branch_id,
                "trad_form": tf,
                "seal_glyph_key": seal_key,
                "shuowen_raw": sw_raw,
                "shuowen_plain": sw_plain,
                "extension_summary": ext_summary,
                "sense_graph": {
                    "nodes": nodes,
                    "edges": edges,
                },
            })

        radical = (primary_sw["radical"] if primary_sw else "") or ""
        comps = primary_sw.get("components", []) if primary_sw else []
        ids_decomp = "".join(comps[:3]) if comps else ""

        entry_obj = {
            "entry_id": entry_id,
            "char": ch,
            "category": category,
            "stage_tags": entry_stages,
            "wordbook_ids": wb_ids,
            "radical": radical,
            "ids_decomposition": ids_decomp,
            "etymology_branches": etymology_branches,
            "senses": final_senses,
        }
        if entry_id in enriched_entries:
            entry_obj = json.loads(json.dumps(enriched_entries[entry_id]))
        if entry_id in locked.get("entries", {}):
            entry_obj.update(locked["entries"][entry_id])

        entries.append(entry_obj)
        entries_by_char[ch] = entry_obj

    # ------------------------------------------------------------------
    # 3. Compile 5 Senior High Textbook Volume Packs + Enrich Core Sentences
    # ------------------------------------------------------------------
    def match_sense_for_annotation(entry: Dict[str, Any], meaning: str, note: str) -> Optional[Dict[str, Any]]:
        """Match a textbook annotation to the best sense of an entry."""
        txt = f"{meaning} {note}"
        best_sense = None
        best_score = 0
        for s in entry["senses"]:
            score = 0
            g = s["gloss"]
            if meaning.strip() == g:
                score += 10
            elif meaning.strip() in g or g in meaning.strip():
                score += 6
            for tok in re.split(r"[、，,；;（）()/\s“”'\"·]+", g):
                if len(tok) >= 1 and tok in txt:
                    score += 2 if len(tok) >= 2 else 1
            if score > best_score:
                best_score = score
                best_sense = s
        return best_sense if best_score >= 2 else entry["senses"][0]

    hs_pack_results: List[Dict[str, Any]] = []
    huoyong_drill_candidates: List[Dict[str, Any]] = []
    total_passages = 0
    total_annotations = 0
    entry_volumes_seen: Dict[str, Set[str]] = {}

    for vol_cfg in HS_VOLUMES:
        vol = vol_cfg["volume"]
        texts = hs_texts_by_vol[vol]
        passages_out: List[Dict[str, Any]] = []
        vol_entry_ids: List[str] = []
        vol_entry_set: Set[str] = set()

        for t_idx, t_item in enumerate(texts):
            raw_id = re.sub(r"^text_", "", t_item["id"])
            slug_id = re.sub(r"[^a-z0-9_]+", "_", raw_id.lower()).strip("_") or f"p{t_idx+1:02d}"
            passage_id = f"p_{vol}_{slug_id}"
            title = t_item["title"].strip()
            author = (t_item.get("author") or "佚名").strip() or "佚名"
            dynasty = (t_item.get("dynasty") or "古代").strip() or "古代"

            aligned_paras = split_passage_paragraphs(t_item)
            # Build paragraph lookup spans in content: [(para_idx, g_start, g_end, p_text)]
            para_bounds = [(i, gs, gs + len(pt), pt) for i, (pt, _tr, gs) in enumerate(aligned_paras)]
            para_anns: Dict[int, List[Dict[str, Any]]] = {i: [] for i in range(len(aligned_paras))}
            para_ann_seen: Dict[int, Set[Tuple[int, int]]] = {i: set() for i in range(len(aligned_paras))}

            content = t_item["content"]
            for ann in t_item.get("annotations", []):
                word = (ann.get("word") or "").strip()
                meaning = (ann.get("meaning") or "").strip()
                note = (ann.get("note") or "").strip()
                if not word or not meaning:
                    continue
                positions = list(ann.get("positions") or [])

                # Recover position safely when positions[] is empty and word matches uniquely or via note snippet
                if not positions:
                    occ = [m.start() for m in re.finditer(re.escape(word), content)]
                    if len(occ) == 1:
                        positions = [occ[0]]
                    elif len(occ) > 1 and note:
                        # Try matching context phrase before colon in note (e.g. "学不可以已：...")
                        snip = re.split(r"[：:；;，,。]", note)[0].strip()
                        if len(snip) >= 2 and word in snip:
                            snip_pos = content.find(snip)
                            if snip_pos >= 0:
                                w_off = snip.find(word)
                                positions = [snip_pos + w_off]

                # Match core entry if single-char core word
                matched_entry = entries_by_char.get(word) if len(word) == 1 else None
                matched_sense = match_sense_for_annotation(matched_entry, meaning, note) if matched_entry else None

                gtags = infer_grammar_tags(word, meaning, note, is_xuci=(word in GAOKAO_18_XUCI))
                gloss_full = meaning if not note else (meaning if meaning in note else f"{meaning}（{note[:40]}）")

                for gpos in positions:
                    # Find containing paragraph
                    for p_idx, gs, ge, p_text in para_bounds:
                        if gs <= gpos and gpos + len(word) <= ge:
                            l_start = gpos - gs
                            l_end = l_start + len(word)
                            if p_text[l_start:l_end] != word:
                                break
                            if (l_start, l_end) in para_ann_seen[p_idx]:
                                break
                            para_ann_seen[p_idx].add((l_start, l_end))

                            ann_pinyin: Optional[str] = None
                            if matched_sense:
                                ann_pinyin = matched_sense["pinyin"]

                            ann_obj = {
                                "span": [l_start, l_end],
                                "surface": word,
                                "sense_id": matched_sense["sense_id"] if matched_sense else None,
                                "entry_id": matched_entry["entry_id"] if matched_entry else None,
                                "gloss": gloss_full[:100],
                                "pinyin": ann_pinyin,
                                "grammar_tags": gtags,
                            }
                            para_anns[p_idx].append(ann_obj)
                            total_annotations += 1

                            if matched_entry:
                                eid = matched_entry["entry_id"]
                                entry_volumes_seen.setdefault(eid, set()).add(vol)
                                if eid not in vol_entry_set:
                                    vol_entry_set.add(eid)
                                    vol_entry_ids.append(eid)

                                # Also enrich core-exam-v1 sentences with textbook context (capped per sense)
                                if matched_sense and sent_counters.get(matched_sense["sense_id"], 0) < 4:
                                    sent_txt, s_off = extract_sentence_containing(p_text, l_start, len(word))
                                    if 4 <= len(sent_txt) <= 45 and sent_txt[s_off:s_off + len(word)] == word:
                                        add_sentence(
                                            entry_id=eid,
                                            sense_id=matched_sense["sense_id"],
                                            char=word,
                                            sense_pinyin=matched_sense["pinyin"],
                                            sense_gloss=meaning,
                                            text=sent_txt,
                                            translation=f"（{title}）{word}：{meaning}" + (f"；{note}" if note else ""),
                                            source_work=title,
                                            explicit_pos=s_off,
                                            extra_grammar_tags=gtags,
                                            extra_stage_tags=[vol],
                                            textbook_volume=vol,
                                        )

                            # Collect verified cilei_huoyong candidates for grammar_drills
                            if "cilei_huoyong" in gtags:
                                sent_txt, s_off = extract_sentence_containing(p_text, l_start, len(word))
                                if 4 <= len(sent_txt) <= 40 and sent_txt[s_off:s_off + len(word)] == word:
                                    huoyong_drill_candidates.append({
                                        "title": title,
                                        "vol": vol,
                                        "word": word,
                                        "meaning": meaning,
                                        "note": note,
                                        "sentence": sent_txt,
                                        "span": [s_off, s_off + len(word)],
                                        "entry_id": matched_entry["entry_id"] if matched_entry else None,
                                        "gtags": gtags,
                                    })
                            break

            paragraphs_list: List[Dict[str, Any]] = []
            for p_idx, (p_text, p_trans, _gs) in enumerate(aligned_paras):
                anns_sorted = sorted(para_anns[p_idx], key=lambda a: (a["span"][0], a["span"][1]))
                _cp, p_tts = pron_engine.annotate(p_text)
                paragraphs_list.append({
                    "para_index": p_idx,
                    "text": p_text,
                    "translation": p_trans,
                    "tts_text": p_tts,
                    "audio_key": f"{passage_id}_p{p_idx:02d}",
                    "annotations": anns_sorted,
                })

            passages_out.append({
                "passage_id": passage_id,
                "textbook_volume": vol,
                "stage": "senior",
                "title": title,
                "author": author,
                "dynasty": dynasty,
                "unit_title": vol_cfg["book_label"],
                "paragraphs": paragraphs_list,
            })
            total_passages += 1

        # Write textbook volume pack
        pack_dir = PACKS_OUT / vol_cfg["pack_id"]
        wb_payload = {
            "schema_version": 1,
            "wordbooks": [
                {
                    "wordbook_id": vol_cfg["wordbook_id"],
                    "title": vol_cfg["wb_title"],
                    "stage": "senior",
                    "kind": "textbook",
                    "textbook_volume": vol,
                    "description": f"统编版高中语文{vol_cfg['book_label']}全册 {len(passages_out)} 篇文言精读与核心词条",
                    "entry_ids": vol_entry_ids,
                    "drill_ids": [],
                    "order": vol_cfg["order"],
                }
            ],
        }
        passages_payload = {
            "schema_version": 1,
            "passages": passages_out,
        }
        wb_sha, wb_size = write_json_lf(pack_dir / "wordbooks.json", wb_payload)
        p_sha, p_size = write_json_lf(pack_dir / "passages.json", passages_payload)

        tb_manifest = {
            "schema_version": 1,
            "pack_id": vol_cfg["pack_id"],
            "pack_type": "textbook",
            "title": vol_cfg["title"],
            "description": f"收录统编版高中语文{vol_cfg['book_label']} {len(passages_out)} 篇文言诗文、逐段译文及教材对齐注释。",
            "version": "1.0.0",
            "min_app_version": "1.0.0",
            "curriculum_standard": "CN-TongBian-2024",
            "textbook_volume": vol,
            "built_at": built_at,
            "stage_coverage": ["senior", vol],
            "counts": {
                "wordbooks": 1,
                "entries": 0,
                "senses": 0,
                "sentences": 0,
                "grammar_drills": 0,
                "passages": len(passages_out),
                "seal_glyphs": 0,
            },
            "shards": [
                {
                    "kind": "wordbooks",
                    "file": "wordbooks.json",
                    "sha256": wb_sha,
                    "size_bytes": wb_size,
                    "item_count": 1,
                },
                {
                    "kind": "passages",
                    "file": "passages.json",
                    "sha256": p_sha,
                    "size_bytes": p_size,
                    "item_count": len(passages_out),
                },
            ],
            "dependencies": ["core-exam-v1"],
        }
        m_sha, _m_size = write_json_lf(pack_dir / "manifest.json", tb_manifest)
        hs_pack_results.append({
            "pack_id": vol_cfg["pack_id"],
            "pack_type": "textbook",
            "title": vol_cfg["title"],
            "description": tb_manifest["description"],
            "version": "1.0.0",
            "min_app_version": "1.0.0",
            "bundled": False,
            "textbook_volume": vol,
            "stage_coverage": ["senior", vol],
            "manifest_url": f"{vol_cfg['pack_id']}/manifest.json",
            "manifest_sha256": m_sha,
            "total_size_bytes": wb_size + p_size,
            "dependencies": ["core-exam-v1"],
            "counts_preview": {
                "entries": 0,
                "senses": 0,
                "sentences": 0,
                "grammar_drills": 0,
                "passages": len(passages_out),
            },
        })

    # Enrich entry stage_tags with HS volumes where the entry actually appeared
    for e in entries:
        vols = sorted(entry_volumes_seen.get(e["entry_id"], set()))
        for v in vols:
            if v not in e["stage_tags"]:
                e["stage_tags"].append(v)

    # ------------------------------------------------------------------
    # 4. Compile Structured 4-Choice Grammar Drills (grammar_drills.json)
    # ------------------------------------------------------------------
    md_text = GUANFU_SKILL.read_text(encoding="utf-8")
    drills: List[Dict[str, Any]] = []
    drill_seq: Dict[str, int] = {}
    seen_drill_stems: Set[Tuple[str, str, str]] = set()

    def make_choices(correct_text: str, distractors: List[str], seed: str) -> List[Dict[str, Any]]:
        uniq_d: List[str] = []
        for d in distractors:
            ds = d.strip()
            if ds and ds != correct_text and ds not in uniq_d:
                uniq_d.append(ds)
        assert len(uniq_d) >= 3, f"Need 3 unique distractors for {correct_text!r}, got {uniq_d}"
        opts = [(correct_text, True)] + [(d, False) for d in uniq_d[:3]]
        # Deterministic rotation based on seed hash so correct choice spreads across A/B/C/D
        h = int(hashlib.md5(seed.encode("utf-8")).hexdigest()[:8], 16)
        rot = h % 4
        # Place correct at index `rot`
        ordered = [None, None, None, None]
        ordered[rot] = opts[0]
        d_iter = iter(opts[1:])
        for i in range(4):
            if ordered[i] is None:
                ordered[i] = next(d_iter)
        letters = ["A", "B", "C", "D"]
        return [
            {"id": letters[i], "text": item[0], "is_correct": item[1]}
            for i, item in enumerate(ordered)
        ]

    def add_drill(
        drill_type: str,
        sub_type: str,
        prompt_sentence: str,
        target_sub: str,
        source_work: str,
        question: str,
        correct_choice: str,
        distractors: List[str],
        explanation: str,
        stage_tags: List[str],
        entry_id: Optional[str] = None,
        explicit_span: Optional[List[int]] = None,
        target_pinyin: Optional[str] = None,
    ) -> None:
        stem = prompt_sentence.strip()
        if len(stem) < 2:
            return
        if (drill_type, stem, target_sub) in seen_drill_stems:
            return
        if explicit_span is not None:
            span = explicit_span
        else:
            idx = stem.find(target_sub)
            if idx < 0:
                return
            span = [idx, idx + len(target_sub)]
        if not (0 <= span[0] < span[1] <= len(stem)):
            return

        seen_drill_stems.add((drill_type, stem, target_sub))
        drill_seq[drill_type] = drill_seq.get(drill_type, 0) + 1
        drill_id = f"d_{drill_type}_{drill_seq[drill_type]:03d}"

        t_char = stem[span[0]:span[1]]
        ctx_py, tts_text = pron_engine.annotate(
            stem,
            target_span=span if len(t_char) == 1 else None,
            target_char=t_char if len(t_char) == 1 else None,
            target_pinyin=target_pinyin,
            target_grammar_tags=["tongjia"] if drill_type == "tongjia" else [],
        )
        choices = make_choices(correct_choice, distractors, seed=f"{drill_id}:{stem}")

        drill_obj = {
            "drill_id": drill_id,
            "drill_type": drill_type,
            "sub_type": sub_type,
            "stage_tags": stage_tags,
            "prompt_sentence": stem,
            "highlight_span": span,
            "source_work": clean_source_work(source_work),
            "question": question,
            "choices": choices,
            "explanation": explanation,
            "tts_text": tts_text,
            "audio_key": drill_id,
            "entry_id": entry_id,
            "context_pinyin": ctx_py,
            "verified": True,
        }
        if drill_id in locked.get("grammar_drills", {}):
            drill_obj.update(locked["grammar_drills"][drill_id])
        drills.append(drill_obj)

    # 4A. gujin_yiyi drills from guanfu-wenyanwen-fanyi Section 3.2 (all 18 rows!)
    gujin_rows = parse_markdown_table(md_text, "3.2 高频实词古今异义表")
    gujin_alt_pool = [
        "奔走、逃跑", "官府、朝廷", "结交、相识", "亲近、依附", "停止、放弃",
        "寻常、普通", "顺从、服从", "谦虚、恭敬", "悲伤、哀痛", "勉励、劝勉",
    ]
    last_gujin_sent = ""
    last_gujin_work = ""
    for row in gujin_rows:
        if len(row) < 4:
            continue
        word, old_m, new_m, ex_cell = row[0], row[1], row[2], row[3]
        if ex_cell.strip() == "同上":
            sent = last_gujin_sent
            work = last_gujin_work
        else:
            m_src = re.search(r"（《([^》]+)》）", ex_cell)
            work = m_src.group(1) if m_src else "中学文言选篇"
            sent = re.sub(r"（[^）]*）", "", ex_cell).strip()
            last_gujin_sent, last_gujin_work = sent, work
        if word == "爪牙":
            old_m = "爪子和牙齿（本义）"
        eid = entries_by_char[word]["entry_id"] if word in entries_by_char else None
        stags = ["junior", "junior_core", "zhongkao_core", "senior"] if work in junior_titles else ["senior", "senior_core"]
        dists = [new_m] + [x for x in gujin_alt_pool if x != old_m and x != new_m and old_m not in x and x not in old_m]
        add_drill(
            drill_type="gujin_yiyi",
            sub_type=f"gujin_{ascii_pinyin_slug(word)}",
            prompt_sentence=sent,
            target_sub=word,
            source_work=work,
            question=f"句中加点词“{word}”的古义解释正确的一项是？",
            correct_choice=old_m,
            distractors=dists[:5],
            explanation=f"古今异义：“{word}”在古文中意为“{old_m}”，而现代汉语多指“{new_m}”，切忌望文生义。",
            stage_tags=stags,
            entry_id=eid,
        )

    # 4B. tongjia drills from guanfu-wenyanwen-fanyi Section 3.3 (all 15 rows!)
    tongjia_rows = parse_markdown_table(md_text, "3.3 通假字速查表")
    tongjia_meaning_map: Dict[Tuple[str, str], Tuple[str, str]] = {
        ("说", "悦"): ("yuè", "愉快、高兴"),
        ("有", "又"): ("yòu", "用于整数与零数之间"),
        ("反", "返"): ("fǎn", "返回、往返"),
        ("知", "智"): ("zhì", "智慧、明智"),
        ("尊", "樽"): ("zūn", "酒杯"),
        ("生", "性"): ("xìng", "天性、资质"),
        ("距", "拒"): ("jù", "把守、拒守"),
        ("内", "纳"): ("nà", "接纳、放进"),
        ("要", "邀"): ("yāo", "邀请"),
        ("蚤", "早"): ("zǎo", "早些、尽早"),
        ("倍", "背"): ("bèi", "背叛、违背"),
        ("畔", "叛"): ("pàn", "背叛"),
        ("属", "嘱"): ("zhǔ", "嘱托、托付"),
        ("见", "现"): ("xiàn", "显现、表现"),
        ("章", "彰"): ("zhāng", "显明、显著"),
    }
    tongjia_distractor_chars = ["悦", "返", "智", "拒", "纳", "邀", "背", "叛", "嘱", "现", "性", "彰", "早", "又", "披", "无"]
    for row in tongjia_rows:
        if len(row) < 4:
            continue
        tj_char, orig_char, sent, src = row[0], row[1], row[2], row[3]
        py, gloss_m = tongjia_meaning_map.get((tj_char, orig_char), (None, "本字之义"))
        correct = f"通“{orig_char}”，意为“{gloss_m}”"
        dists = []
        for dc in tongjia_distractor_chars:
            if dc != orig_char and dc != tj_char:
                dists.append(f"通“{dc}”")
            if len(dists) >= 3:
                break
        work = clean_source_work(src)
        eid = entries_by_char[tj_char]["entry_id"] if tj_char in entries_by_char else None
        stags = ["junior", "junior_core", "zhongkao_core", "senior"] if work in junior_titles else ["senior", "senior_core"]
        add_drill(
            drill_type="tongjia",
            sub_type=f"tongjia_{ascii_pinyin_slug(tj_char)}_{ascii_pinyin_slug(orig_char)}",
            prompt_sentence=sent,
            target_sub=tj_char,
            source_work=work,
            question=f"句中通假字“{tj_char}”的本字及释义正确的一项是？",
            correct_choice=correct,
            distractors=dists,
            explanation=f"通假字识别：“{tj_char}”在此句中通“{orig_char}”" + (f"（读 {py}）" if py else "") + f"，意为“{gloss_m}”。",
            stage_tags=stags,
            entry_id=eid,
            target_pinyin=py,
        )

    # 4C. special_syntax drills from guanfu-wenyanwen-fanyi Section 3.4 + 3.6 + 3.8
    syntax_specs: List[Tuple[str, str, str, str, str, str, List[str], str]] = [
        ("panduanju", "廉颇者，赵之良将也", "者", "廉颇蔺相如列传", "判断句（……者，……也）", ["被动句", "宾语前置句", "定语后置句"], "“……者，……也”是文言最典型的判断句标志，译时补出“是”。"),
        ("panduanju", "此则岳阳楼之大观也", "则", "岳阳楼记", "判断句（……则……也）", ["状语后置句", "被动句", "主谓倒装句"], "副词“则”与句末“也”呼应表肯定判断，译为“这就是……”。"),
        ("beidongju", "为国者无使为积威之所劫哉", "为积威之所劫", "六国论", "被动句（为……所……）", ["判断句", "定语后置句", "省略句"], "“为……所……”为固定被动结构，译作“被积久而成的威势所胁迫”。"),
        ("beidongju", "臣诚恐见欺于王而负赵", "见欺于王", "廉颇蔺相如列传", "被动句（见……于……）", ["宾语前置句", "状语后置句", "判断句"], "“见……于……”是典型被动句标志，“见”表被动，“于”引出施事者“王”。"),
        ("binyu_qianzhi", "句读之不知，惑之不解", "句读之不知", "师说", "宾语前置（“之”字提宾）", ["定语后置句", "被动句", "状语后置句"], "常序为“不知句读，不解惑”，助词“之”作为提宾标志把宾语提前。"),
        ("binyu_qianzhi", "沛公安在", "安在", "鸿门宴", "宾语前置（疑问代词作宾语）", ["主谓倒装句", "定语后置句", "被动句"], "疑问代词“安”作动词“在”的宾语须前置，“安在”即“在安（在哪里）”。"),
        ("binyu_qianzhi", "古之人不余欺也", "不余欺", "石钟山记", "宾语前置（否定句代词作宾语）", ["状语后置句", "判断句", "被动句"], "否定句中代词“余”作宾语前置，“不余欺”即“不欺余（没有欺骗我）”。"),
        ("binyu_qianzhi", "微斯人，吾谁与归", "谁与归", "岳阳楼记", "宾语前置（疑问代词作介词宾语）", ["定语后置句", "被动句", "判断句"], "疑问代词“谁”作介词“与”的宾语提前，“谁与归”即“与谁归”。"),
        ("zhuangyu_houzhi", "青，取之于蓝，而青于蓝", "于蓝", "劝学", "状语后置（介词“于”后置）", ["宾语前置句", "定语后置句", "被动句"], "介宾短语“于蓝”后置于动词/形容词后，翻译时调回谓语前：“从蓝草中提取”“比蓝草更青”。"),
        ("zhuangyu_houzhi", "战于长勺", "于长勺", "曹刿论战", "状语后置（介宾短语后置）", ["定语后置句", "宾语前置句", "主谓倒装句"], "“战于长勺”即“于长勺战”，介词结构作状语后置，译为“在长勺作战”。"),
        ("dingyu_houzhi", "客有吹洞箫者，倚歌而和之", "吹洞箫者", "赤壁赋", "定语后置（中心语＋定语＋者）", ["宾语前置句", "被动句", "判断句"], "“客有吹洞箫者”即“有吹洞箫之客”，定语后置，译时将“吹洞箫的”挪到“客人”前。"),
        ("dingyu_houzhi", "蚓无爪牙之利，筋骨之强", "爪牙之利", "劝学", "定语后置（中心语＋之＋定语）", ["状语后置句", "被动句", "主谓倒装句"], "“爪牙之利，筋骨之强”即“利之爪牙，强之筋骨”，译作“锋利的爪牙、强健的筋骨”。"),
        ("zhuwei_daozhuang", "甚矣，汝之不惠", "甚矣", "愚公移山", "主谓倒装（谓语前置强调）", ["宾语前置句", "被动句", "定语后置句"], "常序为“汝之不惠甚矣”，把谓语“甚矣”提前以加强感叹语气。"),
        ("shenglueju", "一鼓作气，再而衰，三而竭", "再而衰", "曹刿论战", "省略句（省略谓语“鼓”与主语“气”）", ["被动句", "定语后置句", "宾语前置句"], "完整语义为“再（鼓）而（气）衰，三（鼓）而（气）竭”，翻译须补出省略成分。"),
        ("guding_jushi", "学而时习之，不亦说乎", "不亦", "论语·学而", "固定句式：不也……吗（委婉反问）", ["固定句式：恐怕……吧", "固定句式：莫非……吗", "固定句式：与……相比哪个更……"], "“不亦……乎”为固定反问格式，表委婉肯定，译作“不也……吗”。"),
        ("guding_jushi", "求，无乃尔是过与", "无乃", "季氏将伐颛臾", "固定句式：恐怕……吧（委婉推测）", ["固定句式：不也……吗", "固定句式：要……做什么呢", "固定句式：有什么……呢"], "“无乃……乎/与”表委婉推测或责备，整块译作“恐怕……吧”。"),
        ("guding_jushi", "览物之情，得无异乎", "得无", "岳阳楼记", "固定句式：莫非、恐怕……吗（揣测）", ["固定句式：不也……吗", "固定句式：只……", "固定句式：用来……的"], "“得无……乎”为固定揣测格式，译作“莫非……吗”“能不……吗”。"),
        ("guding_jushi", "我孰与城北徐公美", "孰与", "邹忌讽齐王纳谏", "固定句式：与……相比，哪个更……", ["固定句式：恐怕……吧", "固定句式：有什么……呢", "固定句式：没有办法……"], "“孰与”表比较选择，整块译作“与……相比，哪一个更……”。"),
        ("guding_jushi", "孔子云：何陋之有", "何陋之有", "陋室铭", "固定句式：有什么……呢（宾语前置反问）", ["固定句式：不也……吗", "固定句式：恐怕……吧", "固定句式：与……相比哪个更……"], "“何……之有”是带提宾标志“之”的反问格式，译作“有什么……呢”。"),
        ("guding_jushi", "故不积跬步，无以至千里", "无以", "劝学", "固定句式：没有用来……的办法", ["固定句式：莫非……吗", "固定句式：只……", "固定句式：说的就是……"], "“无以”即“无所以”，固定译作“没有用来……的办法”。"),
    ]
    for sub_t, sent, target, work, correct, dists, expl in syntax_specs:
        stags = ["junior", "junior_core", "zhongkao_core", "senior"] if work in junior_titles else ["senior", "senior_core"]
        q = "下列对句中画线固定句式的译法判断正确的一项是？" if sub_t == "guding_jushi" else "该句所属的文言特殊句式类型是？"
        add_drill(
            drill_type="special_syntax",
            sub_type=sub_t,
            prompt_sentence=sent,
            target_sub=target,
            source_work=work,
            question=q,
            correct_choice=correct,
            distractors=dists,
            explanation=expl,
            stage_tags=stags,
        )

    # 4D. xuci_usage drills from fangkuai xuci + extra 7 official Gaokao 18 xuci (target 35+ drills)
    xuci_relation_pool = [
        "表转折（却、但是）", "表承接（就、接着）", "表并列（又、和）", "表修饰（地、着）",
        "表递进（并且、而且）", "表假设（如果、假若）", "表因果（因而、所以）",
        "介词，凭借、用", "介词，因为、由于", "介词，从、自", "介词，比（表比较）",
        "介词，被（表被动）", "介词，替、给", "代词，他/她/它", "代词，什么/为什么",
        "助词，的（定语标志）", "助词，取消句子独立性", "助词，宾语前置标志",
        "助词，定语后置标志", "兼词，相当于“于此”", "语气副词，表推测/反问",
        "判断句标志（就是）",
    ]
    for ch in GAOKAO_18_XUCI:
        ent = entries_by_char.get(ch)
        if not ent:
            continue
        # Pick up to 2 distinct senses per official Gaokao 18 Xuci -> ~36 drills!
        senses_for_drill = ent["senses"][:2]
        # Gather sentences for this entry
        ent_sents = [s for s in sentences if s["entry_id"] == ent["entry_id"]]
        for s_obj in senses_for_drill:
            matching_s = next((x for x in ent_sents if x["sense_id"] == s_obj["sense_id"]), None)
            if not matching_s:
                continue
            correct = f"{s_obj['pos']}：{s_obj['gloss']}"
            # Distractors: other senses of the SAME xuci first (classic Gaokao exam design!), padded from pool
            other_same = [f"{os['pos']}：{os['gloss']}" for os in ent["senses"] if os["sense_id"] != s_obj["sense_id"]]
            dists = other_same + [p for p in xuci_relation_pool if p not in correct and s_obj["gloss"] not in p]
            stags = ["junior", "junior_core", "zhongkao_core", "senior", "xuci_18"] if ch in ZHONGKAO_CORE_CHARS else ["senior", "xuci_18"]
            add_drill(
                drill_type="xuci_usage",
                sub_type=f"xuci_{ascii_pinyin_slug(ch)}",
                prompt_sentence=matching_s["text"],
                target_sub=ch,
                source_work=matching_s["source"]["work"],
                question=f"句中虚词“{ch}”的词性与用法判断正确的一项是？",
                correct_choice=correct,
                distractors=dists,
                explanation=f"“{ch}”在此句中作{s_obj['pos']}，意为“{s_obj['gloss']}”。{s_obj['mnemonic_tip']}",
                stage_tags=stags,
                entry_id=ent["entry_id"],
                explicit_span=matching_s["target_span"],
                target_pinyin=s_obj["pinyin"],
            )

    # 4E. cilei_huoyong drills from verified fangkuai textbook annotations (up to 20 distinct drills)
    huoyong_types = {
        "shidong": "使动用法（使……怎么样）",
        "yidong": "意动用法（以……为……/认为……）",
        "ming_zuo_dong": "名词活用作动词",
        "ming_zuo_zhuang": "名词活用作状语",
    }
    all_hy_labels = list(huoyong_types.values()) + ["形容词活用作名词", "动词活用作名词"]
    hy_added = 0
    for cand in huoyong_drill_candidates:
        if hy_added >= 20:
            break
        sub = next((k for k in huoyong_types if k in cand["gtags"]), None)
        if not sub:
            continue
        correct = huoyong_types[sub]
        dists = [lbl for lbl in all_hy_labels if lbl != correct]
        stags = ["senior", "senior_core", cand["vol"]]
        before_cnt = len(drills)
        add_drill(
            drill_type="cilei_huoyong",
            sub_type=sub,
            prompt_sentence=cand["sentence"],
            target_sub=cand["word"],
            source_work=cand["title"],
            question=f"句中加点词“{cand['word']}”的词类活用类型是？",
            correct_choice=correct,
            distractors=dists,
            explanation=f"词类活用：“{cand['word']}”在此属{correct}，意为“{cand['meaning']}”。{cand['note']}",
            stage_tags=stags,
            entry_id=cand["entry_id"],
            explicit_span=cand["span"],
        )
        if len(drills) > before_cnt:
            hy_added += 1

    # ------------------------------------------------------------------
    # 5. Build Core Wordbooks & Write core-exam-v1 Pack
    # ------------------------------------------------------------------
    gk_120_ids = [entries_by_char[c["char"]]["entry_id"] for c in shici_cards]
    # ------------------------------------------------------------------
    # 4.5 Merge Group-2 Enriched Data (Junior Words + Extracurricular Sentences)
    # ------------------------------------------------------------------
    existing_entry_ids: Set[str] = {e["entry_id"] for e in entries}
    existing_sent_ids: Set[str] = {s["sentence_id"] for s in sentences}

    enriched_jh_words_dir = PIPELINE_DIR / "work" / "enriched_junior_words"
    if enriched_jh_words_dir.exists():
        for bpath in sorted(enriched_jh_words_dir.glob("jh_batch_*.json")):
            bdata = json.loads(bpath.read_text(encoding="utf-8"))
            for eobj in bdata.get("entries", []):
                eid = eobj["entry_id"]
                if eid in existing_entry_ids:
                    continue
                eobj = json.loads(json.dumps(eobj))
                if eid in locked.get("entries", {}):
                    eobj.update(locked["entries"][eid])
                for br in eobj.get("etymology_branches", []):
                    seal_total_branches += 1
                    skey = br.get("seal_glyph_key")
                    if skey and skey not in glyphs_seal_map:
                        g_res = seal_ex.extract_glyph(eobj["char"], trad_form=br.get("trad_form") or eobj["char"])
                        if g_res:
                            glyphs_seal_map[skey] = {
                                "char": eobj["char"],
                                "trad_form": br.get("trad_form") or eobj["char"],
                                "path_d": g_res["path_d"],
                                "unicode_seal": g_res.get("unicode_seal"),
                            }
                            seal_extracted_branches += 1
                        else:
                            br["seal_glyph_key"] = None
                    elif skey and skey in glyphs_seal_map:
                        seal_extracted_branches += 1
                entries.append(eobj)
                entries_by_char.setdefault(eobj["char"], eobj)
                existing_entry_ids.add(eid)
            for sobj in bdata.get("sentences", []):
                sid = sobj["sentence_id"]
                if sid in existing_sent_ids:
                    continue
                sobj = json.loads(json.dumps(sobj))
                if sid in locked.get("sentences", {}):
                    sobj.update(locked["sentences"][sid])
                sentences.append(sobj)
                existing_sent_ids.add(sid)

    enriched_extra_dir = PIPELINE_DIR / "work" / "enriched_extra"
    if enriched_extra_dir.exists():
        for bpath in sorted(enriched_extra_dir.glob("extra_batch_*.json")):
            bdata = json.loads(bpath.read_text(encoding="utf-8"))
            for sobj in bdata.get("sentences", []):
                sid = sobj["sentence_id"]
                if sid in existing_sent_ids:
                    continue
                sobj = json.loads(json.dumps(sobj))
                if sid in locked.get("sentences", {}):
                    sobj.update(locked["sentences"][sid])
                sentences.append(sobj)
                existing_sent_ids.add(sid)

    gk_18_xuci_ids = [entries_by_char[ch]["entry_id"] for ch in GAOKAO_18_XUCI if ch in entries_by_char]
    for xc in xuci_cards:
        eid = entries_by_char[xc["char"]]["entry_id"]
        if eid not in gk_18_xuci_ids:
            gk_18_xuci_ids.append(eid)
    zk_highfreq_ids = [e["entry_id"] for e in entries if "zhongkao_core" in e["stage_tags"]]
    grammar_entry_ids = list(gk_18_xuci_ids)

    xuci_drill_ids = [d["drill_id"] for d in drills if d["drill_type"] == "xuci_usage"]
    junior_drill_ids = [d["drill_id"] for d in drills if "zhongkao_core" in d["stage_tags"]]
    all_drill_ids = [d["drill_id"] for d in drills]

    core_wordbooks = [
        {
            "wordbook_id": "wb_gk_120_shici",
            "title": "高考高频实词精讲（129词）",
            "stage": "senior",
            "kind": "exam_core",
            "description": "覆盖高考必考120实词及9个高频延伸实词，配套说文小篆字源、引申义图谱与真题教材例句。",
            "entry_ids": gk_120_ids,
            "drill_ids": [d["drill_id"] for d in drills if d["drill_type"] in ("gujin_yiyi", "tongjia", "cilei_huoyong")],
            "order": 1,
        },
        {
            "wordbook_id": "wb_gk_18_xuci",
            "title": "高考18个常见文言虚词（含扩展）",
            "stage": "senior",
            "kind": "exam_core",
            "description": "精讲教育部考纲18个文言虚词及7个高频常用虚词，按位置与词性速判用法。",
            "entry_ids": gk_18_xuci_ids,
            "drill_ids": xuci_drill_ids,
            "order": 2,
        },
        {
            "wordbook_id": "wb_zk_highfreq",
            "title": "初高中衔接·中考核心实虚词",
            "stage": "junior",
            "kind": "exam_core",
            "description": "精选统编版初中高频与中考必考文言实虚词，打通初高中衔接断层。",
            "entry_ids": zk_highfreq_ids,
            "drill_ids": junior_drill_ids,
            "order": 3,
        },
        {
            "wordbook_id": "wb_grammar_special",
            "title": "文言虚词与特殊句式专项突破",
            "stage": "all",
            "kind": "grammar_special",
            "description": "集中演练文言虚词、古今异义、通假字、词类活用与判断/被动/倒装/固定句式。",
            "entry_ids": grammar_entry_ids,
            "drill_ids": all_drill_ids,
            "order": 4,
        },
    ]

    core_dir = PACKS_OUT / "core-exam-v1"
    core_shards: List[Dict[str, Any]] = []
    core_total_bytes = 0

    # Write wordbooks.json
    wb_sha, wb_size = write_json_lf(core_dir / "wordbooks.json", {"schema_version": 1, "wordbooks": core_wordbooks})
    core_shards.append({"kind": "wordbooks", "file": "wordbooks.json", "sha256": wb_sha, "size_bytes": wb_size, "item_count": len(core_wordbooks)})
    core_total_bytes += wb_size

    # Shard entries (~50 entries per file)
    ENTRY_SHARD_SIZE = 50
    for i in range(0, len(entries), ENTRY_SHARD_SIZE):
        idx_num = (i // ENTRY_SHARD_SIZE) + 1
        chunk = entries[i:i + ENTRY_SHARD_SIZE]
        fname = f"entries_{idx_num:02d}.json"
        sh_sha, sh_size = write_json_lf(
            core_dir / fname,
            {"schema_version": 1, "shard_id": f"entries_{idx_num:02d}", "entries": chunk},
        )
        core_shards.append({"kind": "entries", "file": fname, "sha256": sh_sha, "size_bytes": sh_size, "item_count": len(chunk)})
        core_total_bytes += sh_size

    # Apply v1.2.1 enriched translations override (if present) so full rebuilds never regress
    enriched_trans_dir = PIPELINE_DIR / "work" / "enriched_v121_trans"
    enriched_trans_map: Dict[str, str] = {}
    if enriched_trans_dir.exists():
        for tf in sorted(enriched_trans_dir.glob("trans_batch_*.json")):
            tdata = json.loads(tf.read_text(encoding="utf-8"))
            titems = tdata["items"] if isinstance(tdata, dict) and "items" in tdata else tdata
            for tit in titems:
                tr = (tit.get("translation") or "").strip()
                if tr:
                    enriched_trans_map[tit["sentence_id"]] = tr
    if enriched_trans_map:
        for s_obj in sentences:
            override_tr = enriched_trans_map.get(s_obj["sentence_id"])
            if override_tr:
                s_obj["translation"] = override_tr
    core_version = "1.1.0" if enriched_trans_map else "1.0.0"

    # Shard sentences (~300 sentences per file)
    SENT_SHARD_SIZE = 300
    for i in range(0, len(sentences), SENT_SHARD_SIZE):
        idx_num = (i // SENT_SHARD_SIZE) + 1
        chunk = sentences[i:i + SENT_SHARD_SIZE]
        fname = f"sentences_{idx_num:02d}.json"
        sh_sha, sh_size = write_json_lf(
            core_dir / fname,
            {"schema_version": 1, "shard_id": f"sentences_{idx_num:02d}", "sentences": chunk},
        )
        core_shards.append({"kind": "sentences", "file": fname, "sha256": sh_sha, "size_bytes": sh_size, "item_count": len(chunk)})
        core_total_bytes += sh_size

    # Write grammar_drills.json
    gd_sha, gd_size = write_json_lf(core_dir / "grammar_drills.json", {"schema_version": 1, "drills": drills})
    core_shards.append({"kind": "grammar_drills", "file": "grammar_drills.json", "sha256": gd_sha, "size_bytes": gd_size, "item_count": len(drills)})
    core_total_bytes += gd_size

    # Write glyphs_seal.json (sorted by key for determinism)
    sorted_glyphs = {k: glyphs_seal_map[k] for k in sorted(glyphs_seal_map.keys())}
    gs_payload = {
        "schema_version": 1,
        "viewBox": "0 0 1000 1000",
        "source_font": "Kaiyuan Small Seal Font (Unicode 18.0 Seal Block / Shuowen Jiezi 1873 CCZ)",
        "license": "OFL-1.1",
        "glyphs": sorted_glyphs,
    }
    gs_sha, gs_size = write_json_lf(core_dir / "glyphs_seal.json", gs_payload)
    core_shards.append({"kind": "glyphs_seal", "file": "glyphs_seal.json", "sha256": gs_sha, "size_bytes": gs_size, "item_count": len(sorted_glyphs)})
    core_total_bytes += gs_size

    total_senses = sum(len(e["senses"]) for e in entries)
    core_manifest = {
        "schema_version": 1,
        "pack_id": "core-exam-v1",
        "pack_type": "core",
        "title": "SinoDrill 中高考文言核心离线包",
        "description": f"内置核心词库：{len(entries)}个中高考高频文言实虚词、说文解字小篆矢量字源、引申义图谱、统编教材与课外迁移例句及五大语法专项题库。",
        "version": core_version,
        "min_app_version": "1.0.0",
        "curriculum_standard": "CN-TongBian-2024",
        "built_at": built_at,
        "stage_coverage": ["junior", "senior", "junior_core", "senior_core", "zhongkao_core", "gaokao_120", "xuci_18"],
        "counts": {
            "wordbooks": len(core_wordbooks),
            "entries": len(entries),
            "senses": total_senses,
            "sentences": len(sentences),
            "grammar_drills": len(drills),
            "passages": 0,
            "seal_glyphs": len(sorted_glyphs),
        },
        "shards": core_shards,
        "dependencies": [],
    }
    core_m_sha, _core_m_size = write_json_lf(core_dir / "manifest.json", core_manifest)

    # ------------------------------------------------------------------
    # 6. Emit Junior High Volume Packs (g7a..g9b: real if enriched, else planned skeleton)
    # ------------------------------------------------------------------
    enriched_jh_passages_dir = PIPELINE_DIR / "work" / "enriched_junior_passages"
    junior_pack_results: List[Dict[str, Any]] = []
    for jv in JUNIOR_PLANNED_VOLUMES:
        jdir = PACKS_OUT / jv["pack_id"]
        vol = jv["volume"]
        enriched_vol_path = enriched_jh_passages_dir / f"vol_{vol}.json"
        enriched_passages: List[Dict[str, Any]] = []
        if enriched_vol_path.exists():
            vdata = json.loads(enriched_vol_path.read_text(encoding="utf-8"))
            enriched_passages = vdata.get("passages", [])

        if enriched_passages:
            j_entry_ids: List[str] = []
            j_entry_seen: Set[str] = set()
            j_ann_count = 0
            for psg in enriched_passages:
                for para in psg.get("paragraphs", []):
                    for ann in para.get("annotations", []):
                        j_ann_count += 1
                        eid = ann.get("entry_id")
                        if eid and eid in existing_entry_ids and eid not in j_entry_seen:
                            j_entry_seen.add(eid)
                            j_entry_ids.append(eid)
            j_wordbooks = [
                {
                    "wordbook_id": f"wb_{vol}",
                    "title": jv["title"],
                    "stage": "junior",
                    "kind": "textbook",
                    "textbook_volume": vol,
                    "description": f"统编版初中语文（{jv['title']}）文言文全篇精读与课内重点词条。",
                    "entry_ids": j_entry_ids,
                    "drill_ids": [],
                    "order": 1,
                }
            ]
            jwb_sha, jwb_size = write_json_lf(jdir / "wordbooks.json", {"schema_version": 1, "wordbooks": j_wordbooks})
            jpsg_sha, jpsg_size = write_json_lf(jdir / "passages.json", {"schema_version": 1, "passages": enriched_passages})
            j_total_bytes = jwb_size + jpsg_size
            j_shards = [
                {"kind": "wordbooks", "file": "wordbooks.json", "sha256": jwb_sha, "size_bytes": jwb_size, "item_count": len(j_wordbooks)},
                {"kind": "passages", "file": "passages.json", "sha256": jpsg_sha, "size_bytes": jpsg_size, "item_count": len(enriched_passages)},
            ]
            j_version = "1.0.0"
            j_title = jv["title"]
            j_desc = f"收录{jv['title']}共 {len(enriched_passages)} 篇文言文精读正文、逐段译文与 {j_ann_count} 条教材对齐注释。"
            total_passages += len(enriched_passages)
            total_annotations += j_ann_count
        else:
            j_wordbooks = []
            jwb_sha, jwb_size = write_json_lf(jdir / "wordbooks.json", {"schema_version": 1, "wordbooks": []})
            j_total_bytes = jwb_size
            j_shards = [
                {"kind": "wordbooks", "file": "wordbooks.json", "sha256": jwb_sha, "size_bytes": jwb_size, "item_count": 0}
            ]
            j_version = "0.1.0-planned"
            j_title = f"{jv['title']}（规划中）"
            j_desc = "即将上线：统编版初中语文文言文全篇精读包（待离线管线洗数入库）。"

        j_manifest = {
            "schema_version": 1,
            "pack_id": jv["pack_id"],
            "pack_type": "textbook",
            "title": j_title,
            "description": j_desc,
            "version": j_version,
            "min_app_version": "1.0.0",
            "curriculum_standard": "CN-TongBian-2024",
            "textbook_volume": vol,
            "built_at": built_at,
            "stage_coverage": ["junior", vol],
            "counts": {
                "wordbooks": len(j_wordbooks),
                "entries": 0,
                "senses": 0,
                "sentences": 0,
                "grammar_drills": 0,
                "passages": len(enriched_passages),
                "seal_glyphs": 0,
            },
            "shards": j_shards,
            "dependencies": ["core-exam-v1"],
        }
        jm_sha, _jm_size = write_json_lf(jdir / "manifest.json", j_manifest)
        junior_pack_results.append({
            "pack_id": jv["pack_id"],
            "pack_type": "textbook",
            "title": j_title,
            "description": j_manifest["description"],
            "version": j_version,
            "min_app_version": "1.0.0",
            "bundled": False,
            "textbook_volume": vol,
            "stage_coverage": ["junior", vol],
            "manifest_url": f"{jv['pack_id']}/manifest.json",
            "manifest_sha256": jm_sha,
            "total_size_bytes": j_total_bytes,
            "dependencies": ["core-exam-v1"],
            "counts_preview": {
                "entries": 0,
                "senses": 0,
                "sentences": 0,
                "grammar_drills": 0,
                "passages": len(enriched_passages),
            },
        })

    # ------------------------------------------------------------------
    # 6.5 Emit Extra Full Shuowen + TongBian Lexicon Pack (extra-shuowen-dict-v1)
    # ------------------------------------------------------------------
    extra_res = build_extra_shuowen_pack(
        core_chars={e["char"] for e in entries},
        built_at=built_at,
    )

    # ------------------------------------------------------------------
    # 7. Emit public/packs/registry.json
    # ------------------------------------------------------------------
    registry = {
        "schema_version": 1,
        "curriculum_standard": "CN-TongBian-2024",
        "updated_at": built_at,
        "packs": [
            {
                "pack_id": "core-exam-v1",
                "pack_type": "core",
                "title": core_manifest["title"],
                "description": core_manifest["description"],
                "version": core_version,
                "min_app_version": "1.0.0",
                "bundled": True,
                "stage_coverage": core_manifest["stage_coverage"],
                "manifest_url": "core-exam-v1/manifest.json",
                "manifest_sha256": core_m_sha,
                "total_size_bytes": core_total_bytes,
                "dependencies": [],
                "counts_preview": {
                    "entries": len(entries),
                    "senses": total_senses,
                    "sentences": len(sentences),
                    "grammar_drills": len(drills),
                    "passages": 0,
                },
            },
            *hs_pack_results,
            *junior_pack_results,
            extra_res["registry_item"],
        ],
    }
    write_json_lf(PACKS_OUT / "registry.json", registry)

    # Also build/preserve extra-exam-v1 in registry.json when v1.2 enriched batches exist
    try:
        from build_extra_exam import build_extra_exam_pack
        build_extra_exam_pack()
    except Exception as exc:
        print(f"  [warn] skipped build_extra_exam_pack hook: {exc}")

    # Also build/preserve extra-exam-v2 in registry.json when v1.3.0 enriched batches exist
    try:
        from build_extra_exam_v2 import build_extra_exam_v2_pack
        build_extra_exam_v2_pack()
    except Exception as exc:
        print(f"  [warn] skipped build_extra_exam_v2_pack hook: {exc}")

    summary = {
        "entries": len(entries),
        "senses": total_senses,
        "sentences": len(sentences),
        "grammar_drills": len(drills),
        "drills_by_type": drill_seq,
        "seal_glyphs": len(sorted_glyphs),
        "seal_branch_coverage": f"{seal_extracted_branches}/{seal_total_branches} ({100.0 * seal_extracted_branches / max(seal_total_branches, 1):.1f}%)",
        "passages": total_passages,
        "annotations": total_annotations,
        "core_size_kb": round(core_total_bytes / 1024.0, 1),
        "hs_total_size_kb": round(sum(p["total_size_bytes"] for p in hs_pack_results) / 1024.0, 1),
        "extra_entries": extra_res["stats"]["extra_entries"],
        "extra_senses": extra_res["stats"]["extra_senses"],
        "extra_sentences": extra_res["stats"]["extra_sentences"],
        "extra_size_mb": extra_res["stats"]["total_size_mb"],
    }
    return summary


if __name__ == "__main__":
    stats = build_all()
    print("=== SinoDrill Pack Build Summary ===")
    for k, v in stats.items():
        print(f"  {k}: {v}")
