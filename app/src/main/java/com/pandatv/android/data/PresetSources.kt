package com.pandatv.android.data

import com.pandatv.android.model.LiveSource
import com.pandatv.android.model.VideoSource

object PresetSources {
    val defaultVODSources: List<VideoSource> = listOf(
        // Pinned Top 4
        VideoSource(
            id = "preset_niuniu",
            name = "牛牛资源",
            apiURL = "https://api.niuniuzy.me/api.php/provide/vod"
        ),
        VideoSource(
            id = "preset_wujin",
            name = "无尽资源",
            apiURL = "https://api.wujinapi.com/api.php/provide/vod",
            backupURLs = listOf(
                "https://api.wujinapi.net/api.php/provide/vod",
                "https://api.wujinapi.me/api.php/provide/vod",
                "https://api.wujinapi.cc/api.php/provide/vod"
            )
        ),
        VideoSource(
            id = "preset_iqiyi",
            name = "爱奇艺资源",
            apiURL = "https://iqiyizyapi.com/api.php/provide/vod"
        ),
        VideoSource(
            id = "preset_modudm",
            name = "魔都动漫",
            apiURL = "https://caiji.moduapi.cc/api.php/provide/vod/from/mdm3u8"
        ),

        // Consolidated General VOD Sources
        VideoSource(
            id = "preset_hongniu",
            name = "红牛资源",
            apiURL = "https://www.hongniuzy2.com/api.php/provide/vod",
            backupURLs = listOf(
                "https://www.hongniuzy2.com/api.php/provide/vod/from/hnm3u8",
                "https://www.hongniuzy3.com/api.php/provide/vod"
            )
        ),
        VideoSource(
            id = "preset_feifan",
            name = "非凡资源",
            apiURL = "https://api.ffzyapi.com/api.php/provide/vod",
            backupURLs = listOf(
                "https://ffzy5.tv/api.php/provide/vod",
                "http://ffzy1.tv/api.php/provide/vod",
                "https://cj.ffzyapi.com/api.php/provide/vod"
            )
        ),
        VideoSource(
            id = "preset_liangzi",
            name = "量子资源",
            apiURL = "https://cj.lziapi.com/api.php/provide/vod",
            backupURLs = listOf("https://lzizy8.com/api.php/provide/vod")
        ),
        VideoSource(
            id = "preset_baofeng",
            name = "暴风资源",
            apiURL = "https://bfzyapi.com/api.php/provide/vod",
            backupURLs = listOf(
                "https://bfzy2.tv/api.php/provide/vod",
                "https://app.bfzyapi.com/api.php/provide/vod"
            )
        ),
        VideoSource(
            id = "preset_modu",
            name = "魔都资源",
            apiURL = "https://www.mdzyapi.com/api.php/provide/vod",
            backupURLs = listOf(
                "https://mdzyapi.com/api.php/provide/vod",
                "https://caiji.moduapi.cc/api.php/provide/vod"
            )
        ),
        VideoSource(
            id = "preset_zuida",
            name = "最大资源",
            apiURL = "https://api.zuidapi.com/api.php/provide/vod",
            backupURLs = listOf("http://zuidazy.me/api.php/provide/vod")
        ),
        VideoSource(
            id = "preset_guangsu",
            name = "光速资源",
            apiURL = "https://api.guangsuapi.com/api.php/provide/vod",
            backupURLs = listOf("https://api.guangsuapi.com/api.php/provide/vod/from/gsm3u8")
        ),
        VideoSource(
            id = "preset_jisu",
            name = "极速资源",
            apiURL = "https://jszyapi.com/api.php/provide/vod",
            backupURLs = listOf("http://www.jisuziyuan.com/api.php/provide/vod")
        ),
        VideoSource(
            id = "preset_huya",
            name = "虎牙资源",
            apiURL = "https://www.huyaapi.com/api.php/provide/vod",
            backupURLs = listOf(
                "https://www.huyaapi.com/api.php/provide/vod/from/hym3u8",
                "https://huyazy.net/api.php/provide/vod"
            )
        ),
        VideoSource(id = "preset_haohua", name = "豪华资源", apiURL = "https://hhzyapi.com/api.php/provide/vod"),
        VideoSource(
            id = "preset_jinying",
            name = "金鹰资源",
            apiURL = "https://jyzyapi.com/api.php/provide/vod",
            backupURLs = listOf(
                "https://jinyingzy.com/api.php/provide/vod",
                "https://jyzyapi.com/provide/vod",
                "https://jyzyapi.com/provide/vod/from/jinyingm3u8/at/json",
                "https://jyzyapi.com/provide/vod/from/jinyingyun/at/json"
            )
        ),
        VideoSource(
            id = "preset_360",
            name = "360资源",
            apiURL = "https://360zy.com/api.php/provide/vod",
            backupURLs = listOf(
                "https://360zyzz.com/api.php/provide/vod",
                "https://360zy.com/api.php/seaxml/vod"
            )
        ),
        VideoSource(
            id = "preset_uku",
            name = "U酷影视",
            apiURL = "https://api.ukuapi88.com/api.php/provide/vod",
            backupURLs = listOf("https://api.ukuapi88.com/api.php/provide/vod/from/ukm3u8")
        ),
        VideoSource(
            id = "preset_ikun",
            name = "ikun资源",
            apiURL = "https://ikunzyapi.com/api.php/provide/vod",
            backupURLs = listOf("https://ikunzyapi.com/api.php/provide/vod/from/ikm3u8/at/json")
        ),
        VideoSource(
            id = "preset_dytt",
            name = "电影天堂",
            apiURL = "http://caiji.dyttzyapi.com/api.php/provide/vod",
            backupURLs = listOf(
                "http://dyttzy5.tv/api.php/provide/vod",
                "http://caiji.dyttzyapi.com/api.php/provide/vod/from/dyttm3u8/at/json"
            )
        ),
        VideoSource(
            id = "preset_subo",
            name = "速播资源",
            apiURL = "https://subocaiji.com/api.php/provide/vod",
            backupURLs = listOf("https://subocj.com/api.php/provide/vod")
        ),
        VideoSource(
            id = "preset_xinlang",
            name = "新浪资源",
            apiURL = "http://api.xinlangapi.com/xinlangapi.php/provide/vod",
            backupURLs = listOf("https://api.xinlangapi.com/xinlangapi.php/provide/vod")
        ),
        VideoSource(
            id = "preset_tianya",
            name = "天涯资源",
            apiURL = "https://tyyszy.com/api.php/provide/vod",
            backupURLs = listOf("https://tyyszyapi.com/api.php/provide/vod")
        ),
        VideoSource(
            id = "preset_muji",
            name = "母鸡资源",
            apiURL = "https://mujiziyuan.com/api.php/provide/vod",
            backupURLs = listOf(
                "https://mujiziyuan00.com/api.php/provide/vod",
                "https://mujiziyuan01.com/api.php/provide/vod"
            )
        ),
        VideoSource(id = "preset_maotai", name = "茅台资源", apiURL = "https://caiji.maotaizy.cc/api.php/provide/vod"),
        VideoSource(id = "preset_maoyan", name = "猫眼资源", apiURL = "https://api.maoyanapi.top/api.php/provide/vod"),
        VideoSource(id = "preset_baidu", name = "百度云资源", apiURL = "https://api.apibdzy.com/api.php/provide/vod"),
        VideoSource(id = "preset_yaya", name = "鸭鸭资源", apiURL = "https://cj.yayazy.net/api.php/provide/vod"),
        VideoSource(id = "preset_shandian", name = "闪电资源", apiURL = "https://sdzyapi.com/api.php/provide/vod"),
        VideoSource(id = "preset_ruyi", name = "如意资源", apiURL = "http://cj.rycjapi.com/api.php/provide/vod"),
        VideoSource(
            id = "preset_youzhi",
            name = "优质资源",
            apiURL = "https://api.yyzy-tv.vip/inc/apijson.php",
            backupURLs = listOf("https://api.1080zyku.com/inc/api_mac10.php")
        ),
        VideoSource(id = "preset_gaoqing", name = "高清资源", apiURL = "https://api.yzzy-api.com/inc/apijson.php"),
        VideoSource(id = "preset_juliang", name = "巨量资源", apiURL = "https://api.juliang.live/api/provide/vod"),
        VideoSource(id = "preset_changzhang", name = "厂长资源", apiURL = "https://api.changzhang.tv/api.php/provide/vod"),
        VideoSource(id = "preset_qlys", name = "奇乐影视", apiURL = "https://www.qlys.cc/api.php/provide/vod"),
        VideoSource(id = "preset_jiju", name = "极剧资源", apiURL = "http://caiji.jjzyapi.com/api.php/provide/vod"),
        VideoSource(id = "preset_ddys", name = "嘀嘀影视", apiURL = "https://dd.jzcbed.xyz/api.php/provide/vod")
    )

    val removedAdultURLs: Set<String> = setOf(
        "http://apilj.com/api.php/provide/vod",
        "https://shayuapi.com/api.php/provide/vod",
        "https://155api.com/api.php/provide/vod",
        "https://fqzy.me/api.php/provide/vod",
        "https://www.jingpinx.com/api.php/provide/vod",
        "https://apiyutu.com/api.php/provide/vod",
        "https://apilsbzy1.com/api.php/provide/vod",
        "https://api.zeqaht.com/api.php/provide/vod",
        "https://api.ddapi.cc/api.php/provide/vod",
        "https://lbapi9.com/api.php/provide/vod"
    )

    val defaultLiveSources: List<LiveSource> = listOf(
        LiveSource(id = "live_1", name = "聚合直播（每日自动更新）", url = "https://raw.githubusercontent.com/erxuw196/libretv-sources/main/live/merged.m3u"),
        LiveSource(id = "live_2", name = "YueChan · 港澳台海外", url = "https://cdn.jsdelivr.net/gh/YueChan/Live@main/GNTV.m3u"),
        LiveSource(id = "live_3", name = "Guovin · 国内IPv4", url = "https://cdn.jsdelivr.net/gh/Guovin/iptv-api@gd/output/ipv4/result.m3u"),
        LiveSource(id = "live_4", name = "Guovin · 全量(含IPv6)", url = "https://cdn.jsdelivr.net/gh/Guovin/iptv-api@gd/output/result.m3u"),
        LiveSource(id = "live_5", name = "suxuang · 国内IPv4", url = "https://cdn.jsdelivr.net/gh/suxuang/myIPTV@main/ipv4.m3u"),
        LiveSource(id = "live_6", name = "aptv · 综合直播", url = "https://cdn.jsdelivr.net/gh/Kimentanm/aptv@master/m3u/iptv.m3u"),
        LiveSource(id = "live_7", name = "裤佬直播", url = "https://iptv.445569.xyz/live.m3u"),
        LiveSource(id = "live_8", name = "mzky checklist", url = "https://raw.githubusercontent.com/mzky/checklist/refs/heads/master/itvlist.m3u"),
        LiveSource(id = "live_9", name = "YanG 集合", url = "https://iptv.yang-1989.xyz/playlist.m3u"),
        LiveSource(id = "live_10", name = "虎牙一起看", url = "https://cdn.jsdelivr.net/gh/Kimentanm/aptv@refs/heads/master/m3u/yqk.m3u"),
        LiveSource(id = "live_11", name = "斗鱼一起看", url = "https://sub.ottiptv.cc/douyuyqk.m3u"),
        LiveSource(id = "live_12", name = "B站直播", url = "https://sub.ottiptv.cc/bililive.m3u"),
        LiveSource(id = "live_13", name = "YY轮播", url = "https://sub.ottiptv.cc/yylunbo.m3u"),
        LiveSource(id = "live_14", name = "咪咕TV", url = "https://eastscreen.tv/iptvlist.php?token=N1pcBwAGHwkCAx8OTFhABgEFAA"),
        LiveSource(id = "live_15", name = "综合直播1线", url = "http://193.123.86.190:14888/TV/iptv.php"),
        LiveSource(id = "live_16", name = "PPV体育", url = "https://jsnzkpg4.pages.dev/https://www.korice.eu.org/ppv_m3u.php"),
        LiveSource(id = "live_17", name = "世界杯", url = "https://ztha.top/TVBox/lib/fwc.m3u"),
        LiveSource(id = "live_18", name = "广播电台", url = "https://cdn.jsdelivr.net/gh/Kimentanm/aptv@master/m3u/radio.m3u"),
        LiveSource(id = "live_19", name = "fanmingming · IPv6专用", url = "https://cdn.jsdelivr.net/gh/fanmingming/live@main/tv/m3u/ipv6.m3u"),
        LiveSource(id = "live_20", name = "zbds · IPv4备用(txt)", url = "https://live.zbds.top/tv/iptv4.txt"),
        LiveSource(id = "live_21", name = "iptv-org 香港", url = "https://iptv-org.github.io/iptv/countries/hk.m3u"),
        LiveSource(id = "live_22", name = "iptv-org 台湾", url = "https://iptv-org.github.io/iptv/countries/tw.m3u"),
        LiveSource(id = "live_23", name = "iptv-org 中国", url = "https://iptv-org.github.io/iptv/countries/cn.m3u"),
        LiveSource(id = "live_24", name = "iptv-org 中文", url = "https://iptv-org.github.io/iptv/languages/zho.m3u"),
        LiveSource(id = "live_25", name = "iptv-org 日本", url = "https://iptv-org.github.io/iptv/countries/jp.m3u"),
        LiveSource(id = "live_26", name = "iptv-org 韩国", url = "https://iptv-org.github.io/iptv/countries/kr.m3u"),
        LiveSource(id = "live_27", name = "iptv-org 美国", url = "https://iptv-org.github.io/iptv/countries/us.m3u"),
        LiveSource(id = "live_28", name = "iptv-org 德国", url = "https://iptv-org.github.io/iptv/countries/de.m3u"),
        LiveSource(id = "live_29", name = "iptv-org 法国", url = "https://iptv-org.github.io/iptv/countries/fr.m3u"),
        LiveSource(id = "live_30", name = "iptv-org 加拿大", url = "https://iptv-org.github.io/iptv/countries/ca.m3u"),
        LiveSource(id = "live_31", name = "iptv-org 澳大利亚", url = "https://iptv-org.github.io/iptv/countries/au.m3u"),
        LiveSource(id = "live_32", name = "iptv-org 俄罗斯", url = "https://iptv-org.github.io/iptv/countries/ru.m3u"),
        LiveSource(id = "live_33", name = "裤佬 Twitch", url = "https://twitch.445569.xyz/live.m3u"),
        LiveSource(id = "live_34", name = "裤佬 TikTok", url = "https://tiktok.445569.xyz/live.m3u")
    )
}
