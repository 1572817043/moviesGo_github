# -*- coding: utf-8 -*-
"""
推荐系统基础数据生成：
1. 新增 185 部电影（15 个类型全覆盖）+ 自绘海报
2. 新增 120 个用户（密码统一 123456）
3. 每个用户 20-45 条观影记录（评分、收藏、时间），含冷启动用户
幂等：按标题/用户名去重，可重复执行。
"""
import os, random, sys, hashlib
from datetime import datetime, timedelta

import pymysql
from PIL import Image, ImageDraw, ImageFont

DB = dict(host="localhost", user="root", password="a1572817043", database="movie_db", charset="utf8mb4")
UPLOAD = r"C:\Users\树叶\Downloads\-movies_project-main\-movies_project-main\backend\movie_uploads"
FONT_BOLD = r"C:\Windows\Fonts\msyhbd.ttc"
FONT_REG = r"C:\Windows\Fonts\msyh.ttc"
PWD_HASH = "$2a$10$vPO8manoxF8eapF0JygVXuzzEB5kMPZUYkURJ6xjtFij7lLdHyWKe"  # 123456
SEED = 20261119

# (title, year, genres, duration, director)
MOVIES = [
    # ---------- 科幻 ----------
    ("星际穿越", 2014, "科幻,剧情", 169, "克里斯托弗·诺兰"),
    ("盗梦空间", 2010, "科幻,悬疑", 148, "克里斯托弗·诺兰"),
    ("火星救援", 2015, "科幻,剧情", 144, "雷德利·斯科特"),
    ("降临", 2016, "科幻,剧情", 116, "丹尼斯·维伦纽瓦"),
    ("银翼杀手2049", 2017, "科幻,悬疑", 164, "丹尼斯·维伦纽瓦"),
    ("沙丘", 2021, "科幻,剧情", 155, "丹尼斯·维伦纽瓦"),
    ("沙丘2", 2024, "科幻,动作", 166, "丹尼斯·维伦纽瓦"),
    ("阿凡达", 2009, "科幻,动作", 162, "詹姆斯·卡梅隆"),
    ("机械姬", 2014, "科幻,悬疑", 108, "亚历克斯·加兰"),
    ("月球", 2009, "科幻,剧情", 97, "邓肯·琼斯"),
    ("第九区", 2009, "科幻,动作", 112, "尼尔·布洛姆坎普"),
    ("太空旅客", 2016, "科幻,爱情", 116, "莫滕·泰杜姆"),
    ("湮灭", 2018, "科幻,悬疑", 115, "亚历克斯·加兰"),
    ("信条", 2020, "科幻,动作", 150, "克里斯托弗·诺兰"),
    ("黑客帝国", 1999, "科幻,动作", 136, "沃卓斯基姐妹"),
    ("头号玩家", 2018, "科幻,动作", 140, "史蒂文·斯皮尔伯格"),
    ("星际迷航3：超越星辰", 2016, "科幻,动作", 122, "林诣彬"),
    ("疯狂的外星人", 2019, "喜剧,科幻", 116, "宁浩"),
    ("上海堡垒", 2019, "科幻,爱情", 107, "滕华涛"),
    ("明日边缘", 2014, "科幻,动作", 113, "道格·里曼"),
    # ---------- 动作 ----------
    ("战狼2", 2017, "动作,战争", 123, "吴京"),
    ("红海行动", 2018, "动作,战争", 138, "林超贤"),
    ("湄公河行动", 2016, "动作,犯罪", 124, "林超贤"),
    ("速度与激情7", 2015, "动作,犯罪", 137, "温子仁"),
    ("碟中谍6：全面瓦解", 2018, "动作,悬疑", 147, "克里斯托弗·麦奎里"),
    ("疾速追杀", 2014, "动作,犯罪", 101, "大卫·雷奇"),
    ("杀破狼2", 2015, "动作,犯罪", 120, "郑保瑞"),
    ("叶问3", 2015, "动作,武侠", 105, "叶伟信"),
    ("怒火·重案", 2021, "动作,犯罪", 126, "陈木胜"),
    ("拆弹专家2", 2020, "动作,犯罪", 121, "邱礼涛"),
    ("007：无暇赴死", 2021, "动作,悬疑", 163, "凯瑞·福永"),
    ("壮志凌云2：独行侠", 2022, "动作,剧情", 131, "约瑟夫·科辛斯基"),
    ("突袭2：暴徒", 2014, "动作,犯罪", 150, "加雷斯·埃文斯"),
    ("疾速追杀4", 2023, "动作,犯罪", 169, "查德·斯塔尔斯基"),
    ("怒火街头", 2022, "动作,犯罪", 110, "陈木胜"),
    # ---------- 喜剧 ----------
    ("夏洛特烦恼", 2015, "喜剧,爱情", 104, "闫非"),
    ("西虹市首富", 2018, "喜剧", 118, "闫非"),
    ("羞羞的铁拳", 2017, "喜剧", 100, "宋阳"),
    ("飞驰人生", 2019, "喜剧,剧情", 98, "韩寒"),
    ("飞驰人生2", 2024, "喜剧,剧情", 121, "韩寒"),
    ("人再囧途之泰囧", 2012, "喜剧", 105, "徐峥"),
    ("心花路放", 2014, "喜剧,爱情", 118, "宁浩"),
    ("年会不能停！", 2023, "喜剧,剧情", 117, "董润年"),
    ("热辣滚烫", 2024, "喜剧,剧情", 129, "贾玲"),
    ("抓娃娃", 2024, "喜剧", 133, "闫非"),
    ("第二十条", 2024, "剧情,喜剧", 141, "张艺谋"),
    ("疯狂动物城", 2016, "动画,喜剧", 109, "拜伦·霍华德"),
    ("让子弹飞", 2010, "喜剧,犯罪", 132, "姜文"),
    ("大赢家", 2020, "喜剧", 97, "于淼"),
    ("一点就到家", 2020, "喜剧,剧情", 97, "许宏宇"),
    # ---------- 剧情 ----------
    ("肖申克的救赎", 1994, "剧情,犯罪", 142, "弗兰克·德拉邦特"),
    ("阿甘正传", 1994, "剧情,爱情", 142, "罗伯特·泽米吉斯"),
    ("当幸福来敲门", 2006, "剧情", 117, "加布里埃莱·穆奇诺"),
    ("绿皮书", 2018, "剧情,喜剧", 130, "彼得·法雷里"),
    ("寄生虫", 2019, "剧情,悬疑", 132, "奉俊昊"),
    ("少年的你", 2019, "剧情,爱情", 135, "曾国祥"),
    ("送你一朵小红花", 2020, "剧情,爱情", 128, "韩延"),
    ("我的姐姐", 2021, "剧情", 127, "殷若昕"),
    ("人生大事", 2022, "剧情", 112, "刘江江"),
    ("隐入尘烟", 2022, "剧情,爱情", 133, "李睿珺"),
    ("八角笼中", 2023, "剧情,动作", 117, "王宝强"),
    ("三大队", 2023, "剧情,犯罪", 132, "戴墨"),
    ("好东西", 2024, "剧情,喜剧", 123, "邵艺辉"),
    ("出走的决心", 2024, "剧情", 106, "尹丽川"),
    ("无名之辈", 2018, "剧情,喜剧", 108, "饶晓志"),
    ("大象席地而坐", 2018, "剧情", 234, "胡波"),
    ("岁月神偷", 2010, "剧情", 117, "罗启锐"),
    ("小偷家族", 2018, "剧情,犯罪", 121, "是枝裕和"),
    # ---------- 悬疑 ----------
    ("误杀", 2019, "悬疑,犯罪", 112, "柯汶利"),
    ("误杀2", 2021, "悬疑,犯罪", 118, "戴墨"),
    ("扬名立万", 2021, "悬疑,喜剧", 123, "刘循子墨"),
    ("悬崖之上", 2021, "悬疑,战争", 120, "张艺谋"),
    ("暴裂无声", 2017, "悬疑,犯罪", 120, "忻钰坤"),
    ("心迷宫", 2014, "悬疑,犯罪", 110, "忻钰坤"),
    ("看不见的客人", 2016, "悬疑,犯罪", 106, "奥里奥尔·保罗"),
    ("利刃出鞘", 2019, "悬疑,喜剧", 130, "莱恩·约翰逊"),
    ("记忆碎片", 2000, "悬疑,犯罪", 113, "克里斯托弗·诺兰"),
    ("禁闭岛", 2010, "悬疑,剧情", 138, "马丁·斯科塞斯"),
    ("七宗罪", 1995, "悬疑,犯罪", 127, "大卫·芬奇"),
    ("沉默的羔羊", 1991, "悬疑,犯罪", 118, "乔纳森·戴米"),
    ("调音师", 2018, "悬疑,喜剧", 139, "斯里兰姆·拉格万"),
    ("消失的爱人", 2014, "悬疑,剧情", 149, "大卫·芬奇"),
    # ---------- 犯罪 ----------
    ("无双", 2018, "犯罪,动作", 130, "庄文强"),
    ("追龙", 2017, "犯罪,动作", 128, "王晶"),
    ("树大招风", 2016, "犯罪", 97, "许学文"),
    ("老炮儿", 2015, "犯罪,剧情", 137, "管虎"),
    ("烈日灼心", 2015, "犯罪,悬疑", 139, "曹保平"),
    ("解救吾先生", 2015, "犯罪", 106, "丁晟"),
    ("火锅英雄", 2016, "犯罪,喜剧", 95, "杨庆"),
    ("暴雪将至", 2017, "犯罪,悬疑", 120, "董越"),
    ("南方车站的聚会", 2019, "犯罪,剧情", 113, "刁亦男"),
    ("除暴", 2020, "犯罪,动作", 95, "刘浩良"),
    ("教父", 1972, "犯罪,剧情", 175, "弗朗西斯·福特·科波拉"),
    ("无间道", 2002, "犯罪,悬疑", 101, "刘伟强"),
    # ---------- 战争 ----------
    ("八佰", 2020, "战争,历史", 147, "管虎"),
    ("金刚川", 2020, "战争,历史", 122, "管虎"),
    ("狙击手", 2022, "战争,历史", 96, "张艺谋"),
    ("拯救大兵瑞恩", 1998, "战争,剧情", 169, "史蒂文·斯皮尔伯格"),
    ("血战钢锯岭", 2016, "战争,历史", 139, "梅尔·吉布森"),
    ("敦刻尔克", 2017, "战争,历史", 106, "克里斯托弗·诺兰"),
    ("1917", 2019, "战争,历史", 119, "萨姆·门德斯"),
    ("狂怒", 2014, "战争,动作", 134, "大卫·阿耶"),
    ("芳华", 2017, "战争,剧情", 136, "冯小刚"),
    # ---------- 动画 ----------
    ("姜子牙", 2020, "动画,奇幻", 110, "程腾"),
    ("白蛇：缘起", 2019, "动画,爱情", 99, "黄家康"),
    ("白蛇2：青蛇劫起", 2021, "动画,奇幻", 131, "黄家康"),
    ("大鱼海棠", 2016, "动画,奇幻", 105, "梁旋"),
    ("西游记之大圣归来", 2015, "动画,动作", 89, "田晓鹏"),
    ("罗小黑战记", 2019, "动画,奇幻", 101, "木头"),
    ("深海", 2023, "动画,奇幻", 112, "田晓鹏"),
    ("长安三万里", 2023, "动画,历史", 168, "谢君伟"),
    ("铃芽之旅", 2022, "动画,奇幻", 122, "新海诚"),
    ("你的名字。", 2016, "动画,爱情", 106, "新海诚"),
    ("千与千寻", 2001, "动画,奇幻", 125, "宫崎骏"),
    ("天空之城", 1986, "动画,奇幻", 125, "宫崎骏"),
    ("寻梦环游记", 2017, "动画,音乐", 105, "李·昂克里奇"),
    ("头脑特工队", 2015, "动画,奇幻", 95, "彼特·道格特"),
    ("蜘蛛侠：平行宇宙", 2018, "动画,动作", 117, "鲍勃·佩尔西凯蒂"),
    ("玩具总动员4", 2019, "动画,喜剧", 100, "乔什·库雷"),
    ("功夫熊猫3", 2016, "动画,喜剧", 95, "吕寅荣"),
    # ---------- 奇幻 ----------
    ("刺杀小说家", 2021, "奇幻,动作", 130, "路阳"),
    ("指环王：护戒使者", 2001, "奇幻,剧情", 178, "彼得·杰克逊"),
    ("霍比特人：意外之旅", 2012, "奇幻,剧情", 169, "彼得·杰克逊"),
    ("哈利·波特与魔法石", 2001, "奇幻,剧情", 152, "克里斯·哥伦布"),
    ("神奇动物在哪里", 2016, "奇幻,剧情", 133, "大卫·叶茨"),
    ("加勒比海盗", 2003, "奇幻,动作", 143, "戈尔·维宾斯基"),
    ("爱丽丝梦游仙境", 2010, "奇幻,剧情", 108, "蒂姆·波顿"),
    ("纳尼亚传奇", 2005, "奇幻,剧情", 143, "安德鲁·亚当森"),
    ("画皮2", 2012, "奇幻,爱情", 131, "乌尔善"),
    ("妖猫传", 2017, "奇幻,悬疑", 129, "陈凯歌"),
    # ---------- 爱情 ----------
    ("你的婚礼", 2021, "爱情,剧情", 115, "韩天"),
    ("后来的我们", 2018, "爱情,剧情", 120, "刘若英"),
    ("前任3：再见前任", 2017, "爱情,喜剧", 120, "田羽生"),
    ("从你的全世界路过", 2016, "爱情,剧情", 113, "张一白"),
    ("七月与安生", 2016, "爱情,剧情", 110, "曾国祥"),
    ("花束般的恋爱", 2021, "爱情,剧情", 124, "土井裕泰"),
    ("怦然心动", 2010, "爱情,剧情", 90, "罗伯·莱纳"),
    ("爱乐之城", 2016, "爱情,音乐", 128, "达米恩·查泽雷"),
    ("时空恋旅人", 2013, "爱情,奇幻", 123, "理查德·柯蒂斯"),
    ("恋恋笔记本", 2004, "爱情,剧情", 123, "尼克·卡萨维茨"),
    ("想见你", 2022, "爱情,悬疑", 107, "黄天仁"),
    ("超时空同居", 2018, "爱情,奇幻", 101, "苏伦"),
    # ---------- 恐怖 ----------
    ("招魂", 2013, "恐怖,悬疑", 112, "温子仁"),
    ("潜伏", 2010, "恐怖,悬疑", 103, "温子仁"),
    ("小丑回魂", 2017, "恐怖,剧情", 135, "安德斯·穆斯切蒂"),
    ("遗传厄运", 2018, "恐怖,剧情", 127, "阿里·艾斯特"),
    ("仲夏夜惊魂", 2019, "恐怖,剧情", 148, "阿里·艾斯特"),
    ("闪灵", 1980, "恐怖,悬疑", 146, "斯坦利·库布里克"),
    ("咒怨", 2002, "恐怖", 92, "清水崇"),
    ("午夜凶铃", 1998, "恐怖,悬疑", 96, "中田秀夫"),
    ("寂静之地", 2018, "恐怖,科幻", 90, "约翰·卡拉辛斯基"),
    ("逃出绝命镇", 2017, "恐怖,悬疑", 104, "乔丹·皮尔"),
    # ---------- 历史 ----------
    ("国王的演讲", 2010, "历史,剧情", 118, "汤姆·霍伯"),
    ("至暗时刻", 2017, "历史,剧情", 125, "乔·赖特"),
    ("辛德勒的名单", 1993, "历史,战争", 195, "史蒂文·斯皮尔伯格"),
    ("卢旺达饭店", 2004, "历史,战争", 121, "特瑞·乔治"),
    ("林肯", 2012, "历史,剧情", 150, "史蒂文·斯皮尔伯格"),
    ("末代皇帝", 1987, "历史,剧情", 163, "贝纳尔多·贝托鲁奇"),
    ("大明劫", 2013, "历史,剧情", 109, "王竞"),
    ("模仿游戏", 2014, "历史,剧情", 114, "莫滕·泰杜姆"),
    ("间谍之桥", 2015, "历史,剧情", 141, "史蒂文·斯皮尔伯格"),
    # ---------- 武侠 ----------
    ("卧虎藏龙", 2000, "武侠,剧情", 120, "李安"),
    ("一代宗师", 2013, "武侠,剧情", 130, "王家卫"),
    ("绣春刀", 2014, "武侠,动作", 111, "路阳"),
    ("绣春刀II：修罗战场", 2017, "武侠,动作", 120, "路阳"),
    ("龙门飞甲", 2011, "武侠,动作", 122, "徐克"),
    ("师父", 2015, "武侠,动作", 109, "徐浩峰"),
    ("箭士柳白猿", 2016, "武侠,动作", 90, "徐浩峰"),
    ("影", 2018, "武侠,剧情", 116, "张艺谋"),
    ("新龙门客栈", 1992, "武侠,动作", 103, "李惠民"),
    # ---------- 纪录片 ----------
    ("我在故宫修文物", 2016, "纪录片", 86, "萧寒"),
    ("二十二", 2015, "纪录片", 99, "郭柯"),
    ("海豚湾", 2009, "纪录片", 92, "路易·西霍尤斯"),
    ("徒手攀岩", 2018, "纪录片", 100, "金国威"),
    ("人生果实", 2017, "纪录片", 91, "伏原健之"),
    ("四个春天", 2017, "纪录片", 105, "陆庆屹"),
    ("棒！少年", 2020, "纪录片", 108, "许慧晶"),
    ("寿司之神", 2011, "纪录片", 81, "大卫·贾柏"),
    # ---------- 音乐 ----------
    ("波西米亚狂想曲", 2018, "音乐,剧情", 134, "布莱恩·辛格"),
    ("海上钢琴师", 1998, "音乐,剧情", 165, "朱塞佩·托纳多雷"),
    ("爆裂鼓手", 2014, "音乐,剧情", 106, "达米恩·查泽雷"),
    ("心灵奇旅", 2020, "动画,音乐", 100, "彼特·道格特"),
    ("放牛班的春天", 2004, "音乐,剧情", 97, "克里斯托夫·巴拉蒂"),
    ("歌曲改变人生", 2013, "音乐,爱情", 104, "约翰·卡尼"),
    ("摇滚校园", 2003, "音乐,喜剧", 108, "理查德·林克莱特"),
    ("神秘巨星", 2017, "音乐,剧情", 150, "阿德瓦·香登"),
]

ACTORS = ["张译", "周冬雨", "易烊千玺", "刘昊然", "王传君", "章宇", "朱一龙", "倪妮", "黄觉", "宋佳",
          "雷佳音", "辛柏青", "张子枫", "段奕宏", "廖凡", "桂纶镁", "王景春", "咏梅", "秦昊", "谭卓"]
DESC_TPL = "《{title}》是{year}年上映的{genre}影片，由{director}执导，{cast}领衔主演。" \
           "影片讲述了一个关于选择与坚持的故事，在{genre_short}类型的表达上完成了兼具观赏性与作者性的尝试。"

# 每个类型的海报配色（深色渐变，两种色）
GENRE_COLORS = {
    "科幻": ((12, 28, 62), (32, 96, 148)), "动作": ((58, 14, 14), (150, 52, 32)),
    "喜剧": ((62, 42, 8), (186, 140, 32)), "剧情": ((26, 30, 38), (78, 92, 110)),
    "爱情": ((66, 18, 40), (178, 74, 108)), "悬疑": ((16, 26, 28), (54, 92, 96)),
    "恐怖": ((14, 14, 14), (66, 24, 24)), "动画": ((20, 46, 74), (72, 150, 190)),
    "奇幻": ((30, 16, 58), (108, 66, 168)), "犯罪": ((22, 22, 24), (96, 74, 44)),
    "战争": ((28, 30, 24), (104, 96, 66)), "历史": ((36, 28, 18), (128, 104, 62)),
    "武侠": ((24, 32, 30), (76, 118, 104)), "纪录片": ((24, 28, 26), (84, 104, 96)),
    "音乐": ((40, 18, 52), (140, 76, 160)),
}


def hexfont(path, size):
    return ImageFont.truetype(path, size)


def wrap(text, font, max_width):
    lines, cur = [], ""
    for ch in text:
        if font.getlength(cur + ch) <= max_width:
            cur += ch
        else:
            lines.append(cur)
            cur = ch
    if cur:
        lines.append(cur)
    return lines


def make_poster(title, year, genre, director, idx):
    w, h = 300, 420
    c1, c2 = GENRE_COLORS.get(genre.split(",")[0], ((20, 20, 24), (80, 80, 90)))
    img = Image.new("RGB", (w, h))
    d = ImageDraw.Draw(img)
    for y in range(h):
        t = y / h
        d.line([(0, y), (w, y)], fill=tuple(int(c1[i] + (c2[i] - c1[i]) * t) for i in range(3)))
    # 顶部类型标签
    f_tag = hexfont(FONT_REG, 15)
    d.rectangle([16, 16, 16 + f_tag.getlength(genre.split(",")[0]) + 18, 44], fill=(0, 0, 0))
    d.text((25, 21), genre.split(",")[0], font=f_tag, fill=(250, 250, 250))
    # 片名（最多 3 行，自动折行）
    f_title = hexfont(FONT_BOLD, 30 if len(title) <= 8 else 26)
    lines = wrap(title, f_title, w - 48)[:3]
    yy = 120
    for ln in lines:
        d.text((24, yy), ln, font=f_title, fill=(255, 255, 255))
        yy += 40
    # 分隔线 + 年份/导演
    d.line([(24, yy + 12), (w - 24, yy + 12)], fill=(255, 255, 255), width=1)
    f_meta = hexfont(FONT_REG, 15)
    d.text((24, yy + 26), f"{year}", font=f_meta, fill=(235, 235, 235))
    for i, ln in enumerate(wrap(director, f_meta, w - 48)[:1]):
        d.text((24, yy + 52), f"导演 {ln}", font=f_meta, fill=(215, 215, 215))
    # 底部装饰
    d.rectangle([0, h - 54, w, h], fill=(0, 0, 0))
    f_b = hexfont(FONT_BOLD, 16)
    d.text((24, h - 38), "CINEMA", font=f_b, fill=(255, 255, 255))
    d.text((w - 92, h - 38), "2026", font=f_b, fill=(190, 190, 190))
    name = f"gen_{idx:03d}.jpg"
    img.save(os.path.join(UPLOAD, name), quality=88)
    return name


MODE = sys.argv[1] if len(sys.argv) > 1 else "full"
LIMIT = int(sys.argv[2]) if len(sys.argv) > 2 else 10 ** 9


def main():
    random.seed(SEED)
    conn = pymysql.connect(**DB, autocommit=False)
    cur = conn.cursor()

    # ---------- 类型映射 ----------
    cur.execute("SELECT id, name FROM genres")
    genre_id = {name: gid for gid, name in cur.fetchall()}

    # ---------- 电影 ----------
    cur.execute("SELECT title FROM movies")
    exist_titles = {r[0] for r in cur.fetchall()}
    cur.execute("SELECT COALESCE(MAX(id),0) FROM movies")
    next_id = cur.fetchone()[0] + 1
    new_movies = []  # (id, title, genres)
    for i, (title, year, genres, dur, director) in enumerate(MOVIES, 1):
        if len(new_movies) >= LIMIT:
            break
        if title in exist_titles:
            continue
        mid = next_id
        next_id += 1
        cast = "，".join(random.sample(ACTORS, 3))
        gshort = genres.split(",")[0]
        desc = DESC_TPL.format(title=title, year=year, genre=genres.replace(",", "/"), director=director,
                               cast=cast, genre_short=gshort)
        price = round(random.uniform(35, 59), 1) + 0.9
        poster = make_poster(title, year, genres, director, i)
        cur.execute(
            "INSERT INTO movies(id,title,director,price,stock,poster_path,trailer_path,description,cast,release_date,duration,genre) "
            "VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)",
            (mid, title, director, price, 120, poster, None, desc, cast,
             f"{year}-{random.randint(1,12):02d}-{random.randint(1,28):02d}", dur, genres))
        for g in genres.split(","):
            if g in genre_id:
                cur.execute("INSERT INTO movie_genre(movie_id, genre_id) VALUES(%s,%s)", (mid, genre_id[g]))
        new_movies.append((mid, title, genres))
    print(f"[movies] inserted={len(new_movies)} total={len(exist_titles) + len(new_movies)}")
    remaining = sum(1 for t in MOVIES if t[0] not in exist_titles and t[0] not in {m[1] for m in new_movies})
    print(f"[movies] remaining_library={remaining}")
    if MODE == "movies":
        conn.commit()
        conn.close()
        return

    # ---------- 用户 ----------
    surnames = list("林沈周陈苏顾许江唐叶白温裴")
    givens = ["一舟", "晚棠", "序言", "雨眠", "知野", "清和", "南枝", "照水", "松月", "半夏",
              "亦寒", "观澜", "迟迟", "见山", "若谷", "星野", "未央", "疏影", "潜川", "拾光",
              "云舟", "听白", "栖迟", "既明", "朝暮", "岁安", "长宁", "与川", "念安", "小满"]
    names = []
    while len(names) < 120:
        n = random.choice(surnames) + random.choice(givens)
        if n not in names:
            names.append(n)
    cur.execute("SELECT name FROM users")
    exist_users = {r[0] for r in cur.fetchall()}
    new_users = []
    for n in names:
        if n in exist_users:
            continue
        cur.execute("INSERT INTO users(name, role, student_id, create_time) VALUES(%s,'user',%s,NOW())", (n, PWD_HASH))
        new_users.append(cur.lastrowid)
    print(f"[users] inserted={len(new_users)}")

    # ---------- 观影记录 ----------
    cur.execute("""CREATE TABLE IF NOT EXISTS watch_history (
        id INT AUTO_INCREMENT PRIMARY KEY,
        user_id INT NOT NULL,
        movie_id INT NOT NULL,
        rating TINYINT NULL,
        favorite TINYINT NOT NULL DEFAULT 0,
        watched_at DATETIME NOT NULL,
        source VARCHAR(16) NOT NULL DEFAULT 'online',
        UNIQUE KEY uk_user_movie(user_id, movie_id),
        KEY idx_user_time(user_id, watched_at),
        KEY idx_movie(movie_id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4""")

    cur.execute("SELECT id, genre FROM movies")
    all_movies = cur.fetchall()
    all_ids = [m[0] for m in all_movies]
    movie_genres = {m[0]: set((m[1] or "").split(",")) - {""} for m in all_movies}
    genre_pool = list(genre_id.keys())

    # 演示账号：TestUser 记录丰富，NewUser 冷启动
    demo = {"TestUser": 42, "NewUser": 0}
    counts_override = {}
    for dn, cnt in demo.items():
        if dn not in exist_users:
            cur.execute("INSERT INTO users(name, role, student_id, create_time) VALUES(%s,'user',%s,NOW())", (dn, PWD_HASH))
            uid = cur.lastrowid
        else:
            cur.execute("SELECT id FROM users WHERE name=%s", (dn,))
            uid = cur.fetchone()[0]
        cur.execute("DELETE FROM watch_history WHERE user_id=%s", (uid,))
        new_users.append(uid)
        counts_override[uid] = cnt

    # 统计每部电影被观看次数，末尾补量保证 CF 有信号
    added = 0
    for ui, uid in enumerate(new_users):
        if uid in counts_override:
            n = counts_override[uid]
        elif ui % 17 == 0:
            n = random.randint(0, 2)  # 冷启动用户
        else:
            n = random.randint(20, 45)
        # 用户偏好：2 个主类型 + 1 个副类型
        prefs = random.sample(genre_pool, 3)
        primary = set(prefs[:2])
        secondary = prefs[2]
        weights = []
        for mid in all_ids:
            gs = movie_genres[mid]
            w = 4.0 if gs & primary else (1.6 if secondary in gs else 0.35)
            weights.append(w)
        picked = set()
        while len(picked) < min(n, len(all_ids)):
            mid = random.choices(all_ids, weights=weights, k=1)[0]
            picked.add(mid)
        rows = []
        base = datetime(2026, 11, 19, 21, 0, 0)
        for mid in picked:
            gs = movie_genres[mid]
            if gs & primary:
                rating = random.choices([5, 4, 3], weights=[5, 4, 1])[0]
            elif secondary in gs:
                rating = random.choices([5, 4, 3], weights=[2, 4, 2])[0]
            else:
                rating = random.choices([4, 3, 2, 1], weights=[1, 4, 4, 1])[0]
            fav = 1 if (rating == 5 and random.random() < 0.35) else 0
            days = int(abs(random.gauss(0, 150))) % 560
            dt = base - timedelta(days=days, hours=random.randint(0, 12), minutes=random.randint(0, 59))
            rows.append((uid, mid, rating, fav, dt.strftime("%Y-%m-%d %H:%M:%S"),
                         random.choice(["online", "online", "online", "offline"])))
        cur.executemany(
            "INSERT IGNORE INTO watch_history(user_id, movie_id, rating, favorite, watched_at, source) VALUES(%s,%s,%s,%s,%s,%s)",
            rows)
        added += len(rows)
    print(f"[history] inserted={added}")

    # 兜底：被看次数 < 6 的电影补几位观众
    cur.execute("SELECT movie_id, COUNT(*) c FROM watch_history GROUP BY movie_id HAVING c < 6")
    thin = [r[0] for r in cur.fetchall()]
    pad = 0
    if thin and new_users:
        cur.execute("SELECT user_id, movie_id FROM watch_history")
        pairs = set(cur.fetchall())
        for mid in thin:
            for uid in random.sample(new_users, min(6, len(new_users))):
                if (uid, mid) in pairs:
                    continue
                dt = datetime(2026, 11, 19) - timedelta(days=random.randint(1, 500))
                cur.execute(
                    "INSERT IGNORE INTO watch_history(user_id,movie_id,rating,favorite,watched_at,source) VALUES(%s,%s,%s,0,%s,'online')",
                    (uid, mid, random.randint(3, 5), dt.strftime("%Y-%m-%d %H:%M:%S")))
                pairs.add((uid, mid))
                pad += 1
    print(f"[history] padded={pad}")

    # 同步收藏表（收藏 = 观影记录里 favorite=1 的抽样）
    cur.execute("DELETE f FROM favorites f JOIN watch_history w ON f.user_id=w.user_id AND f.movie_id=w.movie_id WHERE w.favorite=1")
    cur.execute("""INSERT IGNORE INTO favorites(user_id, movie_id, create_time)
                   SELECT user_id, movie_id, watched_at FROM watch_history WHERE favorite=1""")
    print(f"[favorites] synced={cur.rowcount}")

    conn.commit()
    cur.execute("SELECT COUNT(*) FROM movies")
    print("[total] movies=%s" % cur.fetchone()[0])
    cur.execute("SELECT COUNT(*) FROM users")
    print("[total] users=%s" % cur.fetchone()[0])
    cur.execute("SELECT COUNT(*) FROM watch_history")
    print("[total] watch_history=%s" % cur.fetchone()[0])
    cur.execute("SELECT COUNT(DISTINCT movie_id) FROM watch_history")
    print("[total] distinct_movies_watched=%s" % cur.fetchone()[0])
    conn.close()


if __name__ == "__main__":
    main()
