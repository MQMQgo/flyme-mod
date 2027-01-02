package io.github.mqmqgo.flymemod.lite

// 声明决定分组、顺序和存储键；绘制逻辑统一位于 SettingsItems.kt。
private val FONT_WEIGHTS = listOf(0, 100, 200, 300, 400, 500, 600, 700, 800, 900)
private val FONT_WEIGHT_NAMES = listOf("跟随系统", "极细（100）", "纤细（200）", "细体（300）", "常规（400）", "中等（500）", "半粗（600）", "粗体（700）", "特粗（800）", "超粗（900）")

private fun contour(key: String, title: String, styleKey: String) = SwitchItem(
    key, title, children = listOf(
        SelectItem(styleKey, "轮廓光样式",
            options = listOf("经典", "柔光玻璃"),
            values = listOf(ModuleSettings.CONTOUR_CLASSIC, ModuleSettings.CONTOUR_SOFT),
            subtitle = "经典突出上下亮边，柔光玻璃沿四周向内渐淡",
            resolveInitialValue = { prefs, _ -> ModuleSettings.contourStyle(prefs, styleKey) },
        ),
    ),
)

private val tileGlass = SwitchItem(
    ModuleSettings.EXPERIMENTAL_LIQUID_GLASS, "实验性液态玻璃",
    subtitle = "中央模糊与折射可分别调节，边缘保持折射",
    enabledSubtitle = "点击展开或收起中央模糊与折射设置",
    collapsibleChildren = true,
    children = listOf(
        SliderItem("中央模糊半径", SliderSpec(ModuleSettings.TILE_GLASS_BLUR_DP,
            LiquidGlass.TILE_DEFAULT_DP, 0, LiquidGlass.MAX_DP)),
        SliderItem("中央折射强度", SliderSpec(ModuleSettings.TILE_GLASS_REFRACTION,
            LiquidGlass.REFRACTION_DEFAULT, 0, 100, unit = "%")),
    ),
)

private fun glassTint(key: String, default: Int) = SliderSpec(
    key, default, 0, 100, unit = "%",
    format = { if (it == 100) "100%（不透明）" else "$it%" },
)

private fun glassControls(profile: NotificationGlassProfile) = listOf(
    SwitchItem(
        profile.frostEnabled(), "毛玻璃",
        subtitle = "柔化卡片背景和边缘折射，关闭后保留中央模糊",
        defaultEnabled = LiquidGlass.FROST_ENABLED_DEFAULT,
        children = listOf(
            SliderItem("毛玻璃强度", SliderSpec(profile.frost(), profile.defaultFrost(), 0, 100, unit = "%")),
        ),
    ),
    SliderItem("中央模糊半径", SliderSpec(profile.blur(), LiquidGlass.NOTIFICATION_DEFAULT_DP, 0, LiquidGlass.MAX_DP)),
    SliderItem("中央折射强度", SliderSpec(profile.refraction(), LiquidGlass.REFRACTION_DEFAULT, 0, 100, unit = "%")),
    SliderItem("浅色模式泛白程度", glassTint(profile.white(), LiquidGlass.WHITE_DEFAULT)),
    SliderItem("深色模式加深程度", glassTint(profile.black(), LiquidGlass.BLACK_DEFAULT)),
)

private val notificationGlass = SwitchItem(
    ModuleSettings.NOTIFICATION_EXPERIMENTAL_LIQUID_GLASS, "实验性液态玻璃",
    subtitle = "通知栏与悬浮通知可分别调节毛玻璃、折射和底色",
    enabledSubtitle = "点击展开或收起，通知栏和悬浮通知可分别设置",
    collapsibleChildren = true,
    children = listOf(
        GlassProfilesItem(glassControls(NotificationGlassProfile.SHADE), glassControls(NotificationGlassProfile.POPUP)),
        CustomItem("heads_up_check") { HeadsUpCheckRow() },
    ),
)

internal val SETTINGS_GROUPS: Map<String, List<SettingsGroup>> = mapOf(
    "desktop" to listOf(
        SettingsGroup("轮廓光", listOf(
            contour(ModuleSettings.ICON_CONTOUR, "图标轮廓光", ModuleSettings.ICON_CONTOUR_STYLE),
            contour(ModuleSettings.MENU_CONTOUR, "长按菜单轮廓光", ModuleSettings.MENU_CONTOUR_STYLE),
            contour(ModuleSettings.WIDGET_CONTOUR, "小组件背景轮廓光", ModuleSettings.WIDGET_CONTOUR_STYLE),
        )),
        SettingsGroup("桌面图标设置", listOf(
            SwitchItem(ModuleSettings.LAUNCHER_EXTRA_ROW, "桌面图标增加一行",
                subtitle = "开启与关闭时的桌面布局相互独立", notifyChange = false),
            SwitchItem(ModuleSettings.LAUNCHER_ICON_LABEL_GAP_ENABLED, "增加图标与名称间距",
                slider = SliderSpec(
                    ModuleSettings.LAUNCHER_ICON_LABEL_GAP_DP,
                    ModuleSettings.LAUNCHER_ICON_LABEL_GAP_DEFAULT,
                    ModuleSettings.LAUNCHER_ICON_LABEL_GAP_MIN,
                    ModuleSettings.LAUNCHER_ICON_LABEL_GAP_MAX,
                    unit = "dp",
                ),
            ),
            SwitchItem(ModuleSettings.SYSTEM_ICON_PACK, "系统级应用图标包图标", children = listOf(
                SwitchItem(ModuleSettings.SYSTEM_ICON_PACK_MASK, "为未适配的应用添加形状遮罩",
                    subtitle = "优先使用图标包的遮罩，无法识别统一轮廓时保留原图标", defaultEnabled = true),
            )),
            SwitchItem(ModuleSettings.FIX_ICON_PACK_PREVIEW, "修复选择图标包图标显示"),
            SwitchItem(ModuleSettings.EDIT_APP_ICON_NAME, "允许长按编辑图标和名称"),
            SwitchItem(ModuleSettings.LAUNCHER_HIDE_APP_MENU, "允许长按隐藏应用",
                subtitle = "通过系统隐私空间管理和恢复隐藏的应用"),
        )),
        SettingsGroup("桌面文件夹设置", listOf(
            SwitchItem(ModuleSettings.FOLDER_PAGING, "桌面文件夹水平分页", notifyChange = false),
            SwitchItem(ModuleSettings.FOLDER_CENTER, "桌面文件夹垂直居中", notifyChange = false),
            SwitchItem(ModuleSettings.FOLDER_MENU_ALIGNMENT, "修复文件夹长按菜单对齐"),
            SwitchItem(ModuleSettings.FOLDER_RESTORE_COLOR, "恢复文件夹背景色"),
            SwitchItem(ModuleSettings.FOLDER_RADIUS_ENABLED, "调整文件夹圆角大小",
                slider = SliderSpec(
                    ModuleSettings.FOLDER_RADIUS, ModuleSettings.FOLDER_RADIUS_DEFAULT, 0, ModuleSettings.FOLDER_RADIUS_MAX,
                    unit = "dp",
                ),
            ),
        )),
        SettingsGroup("壁纸设置", listOf(
            SwitchItem(ModuleSettings.WALLPAPER_STARTUP_FIX, "修复开机时壁纸强制调暗", notifyChange = false),
        )),
        SettingsGroup("桌面动画设置", listOf(
            SwitchItem(ModuleSettings.FOLDER_CLOSE_TARGET, "恢复关闭到文件夹动画目标"),
            SwitchItem(ModuleSettings.LOCK_WIDGET_STARTUP_FIX, "修复启动时锁屏小组件异常显示"),
        )),
    ),
    "quick_settings" to listOf(
        SettingsGroup("轮廓光", listOf(
            contour(ModuleSettings.TILES_CONTOUR, "磁贴轮廓光", ModuleSettings.TILES_CONTOUR_STYLE),
            tileGlass,
        )),
        SettingsGroup("控制中心背景", listOf(
            SwitchItem(ModuleSettings.DARKEN, "控制中心背景压暗"),
            SwitchItem(ModuleSettings.BLUR_ENABLED, "自定义背景模糊半径",
                slider = SliderSpec(
                    ModuleSettings.BLUR_RADIUS, ModuleSettings.BLUR_DEFAULT, 0, ModuleSettings.BLUR_MAX,
                    unit = "",
                ),
            ),
            SwitchItem(ModuleSettings.BACKGROUND_SCALE_ENABLED, "自定义背景缩小幅度",
                slider = SliderSpec(
                    ModuleSettings.BACKGROUND_SCALE, ModuleSettings.BACKGROUND_SCALE_DEFAULT, 0, ModuleSettings.BACKGROUND_SCALE_MAX,
                    unit = "%",
                ),
            ),
        )),
        SettingsGroup("控制中心主题", listOf(
            SwitchItem(ModuleSettings.TILE_FOREGROUND_BRIGHTNESS_ENABLED, "修改磁贴图标亮度",
                slider = SliderSpec(
                    ModuleSettings.TILE_FOREGROUND_BRIGHTNESS, ModuleSettings.TILE_FOREGROUND_BRIGHTNESS_DEFAULT, 50, 100,
                    unit = "%", step = 5,
                ),
            ),
            SwitchItem(ModuleSettings.LIGHT, "控制中心磁贴亮色背景",
                slider = SliderSpec(
                    ModuleSettings.LIGHT_OPACITY, ModuleSettings.LIGHT_OPACITY_DEFAULT, 0, ModuleSettings.LIGHT_OPACITY_MAX,
                    unit = "%", step = 5,
                ),
            ),
            SwitchItem(ModuleSettings.TILE_BACKGROUND_COLOR, "控制中心磁贴背景增色", subtitle = "可能影响功耗",
                slider = SliderSpec(
                    ModuleSettings.TILE_BACKGROUND_SATURATION, ModuleSettings.TILE_BACKGROUND_SATURATION_DEFAULT, ModuleSettings.TILE_BACKGROUND_SATURATION_MIN, ModuleSettings.TILE_BACKGROUND_SATURATION_MAX,
                    unit = "%",
                ),
            ),
            SwitchItem(ModuleSettings.TILE_CORNERS, "控制中心磁贴圆角大小",
                slider = SliderSpec(
                    ModuleSettings.TILE_CORNER_PERCENT, ModuleSettings.TILE_CORNER_PERCENT_DEFAULT, ModuleSettings.TILE_CORNER_PERCENT_MIN, ModuleSettings.TILE_CORNER_PERCENT_MAX,
                    unit = "%",
                ),
            ),
            CustomItem("control_center_style") { ControlCenterStylePreference() },
            SwitchItem(ModuleSettings.SLIDER_ACTIVE_CORNERS, "音量/亮度条激活区域圆角"),
            SwitchItem(ModuleSettings.CIRCLE_SMALL_TILES, "1×1 磁贴强制圆形"),
            SwitchItem(ModuleSettings.OUTSIDE_SMALL_TILE_LABELS, "整排 1×1 磁贴在外侧显示文字"),
        )),
        SettingsGroup("控制中心时钟", listOf(
            SelectItem(ModuleSettings.CONTROL_CENTER_CLOCK_FONT, "控制中心时钟字体", ModuleSettings.CLOCK_FONT_NAMES.toList()),
            SelectItem(ModuleSettings.CONTROL_CENTER_CLOCK_WEIGHT, "控制中心时钟字重", FONT_WEIGHT_NAMES, FONT_WEIGHTS),
            SwitchItem(ModuleSettings.CONTROL_CENTER_CLOCK_MONOSPACE, "控制中心时钟字体等宽"),
            SwitchItem(ModuleSettings.CONTROL_CENTER_CLOCK_DATE_UP, "控制中心时钟日期上移",
                slider = SliderSpec(
                    ModuleSettings.CONTROL_CENTER_CLOCK_DATE_UP_DISTANCE,
                    ModuleSettings.CONTROL_CENTER_CLOCK_DATE_UP_DISTANCE_DEFAULT, 0, 40,
                    unit = "dp",
                ),
            ),
            SwitchItem(ModuleSettings.CONTROL_CENTER_SINGLE_LINE, "控制中心时钟日期单行",
                slider = SliderSpec(
                    ModuleSettings.CONTROL_CENTER_SINGLE_LINE_SIZE, ModuleSettings.CONTROL_CENTER_SINGLE_LINE_SIZE_DEFAULT,
                    ModuleSettings.CONTROL_CENTER_SINGLE_LINE_SIZE_MIN, ModuleSettings.CONTROL_CENTER_SINGLE_LINE_SIZE_MAX,
                    unit = "sp",
                ),
            ),
            SwitchItem(ModuleSettings.HIDE_LUNAR, "隐藏农历日期"),
        )),
        SettingsGroup("控制中心布局", listOf(
            SwitchItem(ModuleSettings.SCALE, "控制中心操作区域放大"),
            SwitchItem(ModuleSettings.RESTORE_COLLAPSED_CARD_HEIGHT, "恢复合并控制中心折叠状态磁贴高度"),
            SwitchItem(ModuleSettings.COMBINED_COLLAPSED_TILE_ROW, "合并控制中心折叠态增加一行开关"),
            SwitchItem(ModuleSettings.COMBINED_FILTER_SETTINGS, "合并中心不重要通知按钮替换为设置"),
            SwitchItem(ModuleSettings.COMBINED_NOTIFICATION_WIDTH, "增大合并控制中心通知宽度"),
            SwitchItem(ModuleSettings.SPLIT_NETWORK_CARD, "网络卡片分离", children = listOf(
                SelectItem(ModuleSettings.NETWORK_CARD_FOLD_MODE, "分离网络卡片折叠逻辑", listOf(
                    "关闭", "同行为未在播放卡片时折叠吞并", "播放时上移并添加播放卡片",
                )),
            )),
            SwitchItem(ModuleSettings.WIFI_LABEL, "无线网络替换为 Wi-Fi"),
            SwitchItem(ModuleSettings.ANIMATED_MUTE_SLASH, "动画式斜划线静音图标"),
            SwitchItem(ModuleSettings.OPTIMIZE_2X1_TEXT, "2×1 卡片文字布局优化"),
            SwitchItem(ModuleSettings.CONTROL_CENTER_BUTTON_BACKGROUND, "右上角设置按钮增加背景"),
            SwitchItem(ModuleSettings.CONTROL_CENTER_BUTTONS_UP, "控制中心设置按钮上移",
                slider = SliderSpec(
                    ModuleSettings.CONTROL_CENTER_BUTTONS_UP_DISTANCE, 8, 0, 40,
                    unit = "dp",
                ),
            ),
            SwitchItem(ModuleSettings.COMBINED_EXPAND_SINK_ENABLED, "合并通控中心展开时下沉",
                slider = SliderSpec(
                    ModuleSettings.COMBINED_EXPAND_SINK_DP,
                    ModuleSettings.COMBINED_EXPAND_SINK_DEFAULT,
                    ModuleSettings.COMBINED_EXPAND_SINK_MIN,
                    ModuleSettings.COMBINED_EXPAND_SINK_MAX,
                    unit = "dp",
                ),
            ),
        )),
        SettingsGroup("播放控制", listOf(
            SwitchItem(ModuleSettings.FIX_MEDIA_STARTUP, "禁用主动显示未播放媒体"),
        )),
        SettingsGroup("控制中心动画", listOf(
            SwitchItem(ModuleSettings.SEPARATE_SHADE_SWIPE, "分离控制中心与通知中心双向滑动切换"),
            SwitchItem(ModuleSettings.FIX_MEDIA_SWIPE, "播放控制侧滑删除分段动画"),
            SwitchItem(ModuleSettings.COMBINED_PULL_ANIMATION, "修复控制中心开启/关闭动画"),
            SwitchItem(ModuleSettings.SECONDARY_EXPANSION_FIX, "修复合并控制中心二次展开动画"),
            SwitchItem(ModuleSettings.QS_TRANSLATION_ORIGIN, "修复控制中心位移基准点"),
            SwitchItem(ModuleSettings.COMBINED_COLLAPSE_FIX, "修复合并控制中心上拉动画起始位置"),
            SwitchItem(ModuleSettings.COMBINED_EMPTY_SHADE_KEEP_OPEN, "合并控制中心清空通知后保持开启"),
            SwitchItem(ModuleSettings.COMBINED_EMPTY_SHADE_ALWAYS_COLLAPSED, "合并控制中心无通知时始终折叠"),
        )),
        SettingsGroup("亮度调节设置", listOf(
            SwitchItem(ModuleSettings.BRIGHTNESS_ICON_AUTO_TOGGLE, "允许亮度图标点击切换自动亮度"),
            SelectItem(
                key = ModuleSettings.TRUE_TONE_MODE,
                title = "原彩显示实现",
                options = listOf("关闭", "基于亮度", "基于色温传感器"),
                values = listOf(
                    ModuleSettings.TRUE_TONE_OFF,
                    ModuleSettings.TRUE_TONE_BRIGHTNESS,
                    ModuleSettings.TRUE_TONE_SENSOR,
                ),
                defaultValue = ModuleSettings.TRUE_TONE_OFF,
                subtitleProvider = { ctx ->
                    if (TrueToneSensorSupport.hasColorTempSensor(ctx)) null else "当前设备无色温传感器"
                },
                disabledIndices = { ctx ->
                    if (TrueToneSensorSupport.hasColorTempSensor(ctx)) emptySet() else setOf(2)
                },
                resolveInitialValue = { prefs, ctx ->
                    val mode = ModuleSettings.trueToneMode(prefs)
                    if (mode == ModuleSettings.TRUE_TONE_SENSOR && !TrueToneSensorSupport.hasColorTempSensor(ctx)) {
                        ModuleSettings.TRUE_TONE_OFF
                    } else {
                        mode
                    }
                },
            ),
        )),
        SettingsGroup("音量调节设置", listOf(
            SwitchItem(ModuleSettings.EARPHONE_NOISE_CONTROL, "音量条显示切换降噪模式图标"),
            SwitchItem(ModuleSettings.HEYMELODY_NOISE_CONTROL, "支持 OPPO/一加耳机降噪控制",
                enabledSubtitle = "需安装欢律并完成绑定"),
            SelectItem(ModuleSettings.VOLUME_FIRST_FOUR, "修改音量调节前四小格", listOf("不修改", "合并为两中格", "合并为一大格")),
        )),
        SettingsGroup("添加面板", listOf(
            SwitchItem(ModuleSettings.ADD_PANEL_NAMES, "添加面板始终显示磁贴名称"),
        )),
    ),
    "notification" to listOf(
        SettingsGroup("轮廓光", listOf(
            contour(ModuleSettings.NOTIFICATION_CONTOUR, "通知轮廓光", ModuleSettings.NOTIFICATION_CONTOUR_STYLE),
            notificationGlass,
        )),
        SettingsGroup("通知中心主题", listOf(
            SwitchItem(ModuleSettings.NOTIFICATION_BLUR_ENABLED, "自定义背景模糊半径",
                slider = SliderSpec(
                    ModuleSettings.NOTIFICATION_BLUR_RADIUS, ModuleSettings.NOTIFICATION_BLUR_DEFAULT, 0, ModuleSettings.BLUR_MAX,
                    unit = "",
                ),
            ),
            SwitchItem(ModuleSettings.NOTIFICATION_LIGHT_MODE_ENABLED, "浅色模式通知亮色背景",
                subtitle = "白色背景的不透明度，0% 全透明，100% 纯白",
                slider = SliderSpec(
                    ModuleSettings.NOTIFICATION_LIGHT_OPACITY_LIGHT, ModuleSettings.NOTIFICATION_LIGHT_OPACITY_LIGHT_DEFAULT,
                    0, 100, unit = "%", step = 5, preserveStoredValue = true,
                ),
            ),
            SwitchItem(ModuleSettings.NOTIFICATION_DARK_MODE_ENABLED, "深色模式通知亮色背景",
                slider = SliderSpec(
                    ModuleSettings.NOTIFICATION_LIGHT_OPACITY_DARK, ModuleSettings.NOTIFICATION_LIGHT_OPACITY_DARK_DEFAULT,
                    0, 100, unit = "%", step = 5, preserveStoredValue = true,
                ),
            ),
            SwitchItem(ModuleSettings.NOTIFICATION_BACKGROUND_COLOR, "通知背景增色", subtitle = "可能影响功耗",
                slider = SliderSpec(
                    ModuleSettings.NOTIFICATION_BACKGROUND_SATURATION, ModuleSettings.TILE_BACKGROUND_SATURATION_DEFAULT, ModuleSettings.TILE_BACKGROUND_SATURATION_MIN, ModuleSettings.TILE_BACKGROUND_SATURATION_MAX,
                    unit = "%",
                ),
            ),
            SwitchItem(ModuleSettings.NOTIFICATION_CUSTOM_CORNERS, "通知圆角大小",
                slider = SliderSpec(
                    ModuleSettings.NOTIFICATION_CORNER_PERCENT, ModuleSettings.TILE_CORNER_PERCENT_DEFAULT, ModuleSettings.TILE_CORNER_PERCENT_MIN, ModuleSettings.TILE_CORNER_PERCENT_MAX,
                    unit = "%",
                ),
            ),
            SwitchItem(ModuleSettings.EMPTY_SHADE_SHRINK_FADE_ENABLED, "暂无通知提示文字缩小淡出",
                slider = SliderSpec(
                    ModuleSettings.EMPTY_SHADE_SHRINK_FADE_PERCENT,
                    ModuleSettings.EMPTY_SHADE_SHRINK_FADE_DEFAULT,
                    ModuleSettings.EMPTY_SHADE_SHRINK_FADE_MIN,
                    ModuleSettings.EMPTY_SHADE_SHRINK_FADE_MAX,
                    unit = "%",
                ),
            ),
        )),
        SettingsGroup("通知中心设置", listOf(
            SwitchItem(ModuleSettings.NOTIFICATION_STACK, "通知堆叠",
                subtitle = "只堆叠底部放不下的通知，轻点或上滑展开",
                children = listOf(
                    SwitchItem(ModuleSettings.NOTIFICATION_STACK_LIMIT, "限制堆叠动画速度",
                        subtitle = "只限制展开和收拢，列表滚动仍跟手",
                        enabledSubtitle = "点此调节速度上限，100% 时完整展开最快需 ${NotificationStackMotion.FULL_TRAVEL_MS} 毫秒",
                        defaultEnabled = true,
                        slider = SliderSpec(
                            ModuleSettings.NOTIFICATION_STACK_SPEED, NotificationStackMotion.DEFAULT_SPEED,
                            NotificationStackMotion.MIN_SPEED, NotificationStackMotion.MAX_SPEED, unit = "%", step = 10,
                        ),
                    ),
                    SwitchItem(ModuleSettings.NOTIFICATION_STACK_ALL, "整组沉底",
                        subtitle = "仅在解锁后的通知中心生效，滑块调节整组通知的堆叠起点",
                        slider = SliderSpec(
                            ModuleSettings.NOTIFICATION_STACK_ANCHOR, NotificationStackLayout.DEFAULT_DP,
                            NotificationStackLayout.MIN_DP, NotificationStackLayout.MAX_DP, unit = "dp", step = 5,
                        ),
                    ),
                ),
            ),
            CustomItem("disable_notification_bubbles") { NotificationBubblesPreference() },
            SwitchItem(ModuleSettings.NOTIFICATION_SWIPE_SEGMENTS, "通知侧滑删除分段动画"),
            SwitchItem(ModuleSettings.HEADS_UP_WIDTH, "增加浮动通知宽度"),
            SwitchItem(ModuleSettings.NOTIFICATION_READ_LAYER_FIX, "修复已读通知动画层级"),
            SwitchItem(ModuleSettings.NATIVE_NOTIFICATION_EXPANSION, "恢复原生通知下滑展开"),
            SwitchItem(ModuleSettings.MONOCHROME_NOTIFICATION_ACTIONS, "通知操作按钮改为黑白色"),
            SwitchItem(ModuleSettings.DISABLE_GOOGLE_NOTIFICATION_SUGGESTIONS, "禁用 Google 通知建议操作"),
        )),
        SettingsGroup("状态栏图标", listOf(
            SwitchItem(ModuleSettings.ORIGINAL_NOTIFICATION_ICONS, "恢复原生第三方通知图标"),
            SwitchItem(ModuleSettings.STATUS_BAR_LYRIC_AVOID, "避让第三方状态栏歌词"),
            SwitchItem(ModuleSettings.HIDE_STATUS_BAR_LYRIC_ICON, "隐藏状态栏歌词图标"),
        )),
        SettingsGroup("状态栏图标隐藏", listOf(
            SwitchItem(StatusIcon.SLEEP.key, "隐藏睡眠模式图标"),
            SwitchItem(StatusIcon.VPN.key, "隐藏 VPN 图标"),
            SwitchItem(StatusIcon.LOCATION.key, "隐藏定位图标"),
            SwitchItem(StatusIcon.CAST.key, "隐藏投屏图标"),
            SwitchItem(StatusIcon.HOTSPOT.key, "隐藏热点图标"),
            SwitchItem(StatusIcon.BLUETOOTH.key, "隐藏蓝牙图标"),
            SwitchItem(StatusIcon.SCREEN_RECORD.key, "隐藏屏幕录制图标"),
            SwitchItem(StatusIcon.CAMERA.key, "隐藏摄像头使用图标"),
            SwitchItem(StatusIcon.MICROPHONE.key, "隐藏麦克风使用图标"),
        )),
        SettingsGroup("状态栏字体", listOf(
            SelectItem(ModuleSettings.STATUS_BAR_CLOCK_FONT, "状态栏字体", ModuleSettings.CLOCK_FONT_NAMES.toList()),
            SelectItem(ModuleSettings.STATUS_BAR_CLOCK_WEIGHT, "状态栏字体字重", FONT_WEIGHT_NAMES, FONT_WEIGHTS),
            SwitchItem(ModuleSettings.STATUS_BAR_CLOCK_MONOSPACE, "状态栏字体等宽"),
            SwitchItem(ModuleSettings.STATUS_BAR_CLOCK_SPACING_ENABLED, "状态栏字间距",
                slider = SliderSpec(
                    ModuleSettings.STATUS_BAR_CLOCK_SPACING, 0, -10, 10,
                    format = { String.format(java.util.Locale.US, "%.2fem", it / 100f) },
                ),
            ),
        )),
    ),
)
