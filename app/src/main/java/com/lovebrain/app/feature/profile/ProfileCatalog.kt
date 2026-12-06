package com.lovebrain.app.feature.profile

import com.lovebrain.app.model.ProfileCategory

data class ProfileChoiceGroup(
    val id: String,
    val label: String,
    val options: List<String>,
    val single: Boolean = false
)

object ProfileCatalog {
    val introPresets = listOf(
        "理性思考，真诚表达，\n在关系中追求理解与共鸣。",
        "真诚表达，保持好奇。",
        "理性思考，感性生活。",
        "保持独立，也期待共鸣。"
    )

    private val categories = mapOf(
        ProfileCategory.INTERESTS to listOf(
            ProfileChoiceGroup("culture", "文化娱乐", listOf("阅读", "电影", "音乐", "动漫", "游戏", "摄影", "展览", "写作")),
            ProfileChoiceGroup("sport", "运动户外", listOf("健身", "跑步", "篮球", "羽毛球", "游泳", "骑行", "徒步", "滑雪")),
            ProfileChoiceGroup("life", "生活探索", listOf("旅行", "咖啡", "美食", "烹饪", "宠物", "数码", "产品设计", "手工"))
        ),
        ProfileCategory.FAMILY to listOf(
            ProfileChoiceGroup("raised", "成长环境", listOf("与父母一起生活", "与一方家长生活", "与祖辈生活", "与其他亲人生活", "多地成长", "不愿透露"), single = true),
            ProfileChoiceGroup("siblings", "兄弟姐妹", listOf("独生子女", "有哥哥姐姐", "有弟弟妹妹", "有多位兄弟姐妹", "不愿透露"), single = true),
            ProfileChoiceGroup("atmosphere", "家庭沟通氛围", listOf("经常交流", "较少表达感受", "注重个人空间", "重视家庭聚会", "沟通方式较多样", "不愿透露")),
            ProfileChoiceGroup("contact", "目前联系", listOf("经常联系", "偶尔联系", "同住", "较少联系", "不愿透露"), single = true)
        ),
        ProfileCategory.EXPERIENCE to listOf(
            ProfileChoiceGroup("study", "学习与工作", listOf("大学生活", "研究生经历", "海外留学", "职场成长", "创业尝试", "跨行业转型", "独立生活")),
            ProfileChoiceGroup("relation", "感情经历", listOf("初恋", "长期关系", "异地恋", "单身生活", "分手复盘", "不愿透露")),
            ProfileChoiceGroup("life", "生活经历", listOf("独自旅行", "跨城市生活", "海外生活", "搬家迁居", "个人成长", "志愿活动"))
        ),
        ProfileCategory.VALUES to listOf(
            ProfileChoiceGroup("principles", "我看重的", listOf("真诚", "独立", "尊重", "信任", "平等", "责任感", "共同成长", "稳定感")),
            ProfileChoiceGroup("bounds", "我希望被尊重的", listOf("个人空间", "隐私", "独处时间", "职业选择", "社交自由", "拒绝的权利", "金钱边界"))
        ),
        ProfileCategory.HABITS to listOf(
            ProfileChoiceGroup("schedule", "作息", listOf("早起型", "夜猫子", "规律作息", "弹性作息"), single = true),
            ProfileChoiceGroup("weekend", "休息日", listOf("宅家", "健身", "阅读", "朋友聚会", "探索新店", "户外活动", "陪伴家人")),
            ProfileChoiceGroup("rhythm", "日常节奏", listOf("工作忙碌", "学习为主", "通勤较多", "经常出差", "时间较自由"))
        ),
        ProfileCategory.TAGS to listOf(
            ProfileChoiceGroup("traits", "个性标签", listOf("理性思考", "深度沟通", "喜欢规划", "独立自主", "慢热", "外向", "幽默", "细节控", "松弛感", "执行力强", "感性", "直率", "好奇心强", "重视成长"))
        )
    )

    fun groups(category: ProfileCategory): List<ProfileChoiceGroup> = categories.getValue(category)
}
