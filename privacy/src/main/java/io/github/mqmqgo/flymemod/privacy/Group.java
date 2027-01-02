package io.github.mqmqgo.flymemod.privacy;

/** The first four groups are the only ones included in the normal protection preview. */
enum Group {
    REPORTS("系统数据上报", "关闭体验收集、行为日志和崩溃上报", true,
            "会减少厂商收到的诊断信息。保留安装包验证和系统安全服务。"),
    CARRIER("运营商自注册", "停用自注册和用量统计服务", true,
            "可能影响运营商的自动配置。默认只停用，保留应用和数据。"),
    DIAGNOSTICS("统计与诊断", "停用 Flyme 和高通的统计组件", true,
            "反馈、抓取故障日志和部分性能分析可能不可用。常驻进程可能需要重启手机后才会退出。"),
    TRACKING("广告与埋点", "仅停用云广告和行为统计服务", true,
            "只处理下列服务，不停用整个设置、权限管理或云服务应用。"),
    BACKGROUND("后台运行限制", "限制厂商服务在后台运行", false,
            "会影响推送、跨设备同步、应用商店和网络定位。请仅选择不需要的服务。"),
    UPDATES("系统与智能更新", "单独管理自动更新和系统升级服务", false,
            "停用系统升级服务可能错过安全补丁。若只想关闭自动更新，请只选智能更新。"),
    LOCATION("后台定位与离线查找", "管理定位例外和配对设备定位", false,
            "可能影响导航、查找设备和蓝牙配件。此处不改动账号防盗开关。查找手机请在系统设置中管理。"),
    HOSTS("域名拦截", "通过 Hosts 拦截统计和广告请求", false,
            "影响所有使用系统 Hosts 的应用。其他 Hosts 挂载存在时不会覆盖。应用自带的 DNS 可能绕过规则。");

    final String title, subtitle, warning;
    final boolean basic;

    Group(String title, String subtitle, boolean basic, String warning) {
        this.title = title;
        this.subtitle = subtitle;
        this.basic = basic;
        this.warning = warning;
    }
}
