package com.zzh.goodshare.core.ai

/** ML Kit 基础图片标注模型的离线中文映射（2026-09-29；lib/ai/image_labels_zh.dart 逐字移植）。
 *
 *  模型 base 变体（**bundled**，离线可用）输出英文 ImageNet 类名（约 400 类常见物体）。
 *  本表覆盖高频常见类，未命中则回退英文原文（[imageLabelZh] 返回 null 即不映射）。
 *  纯静态表、零依赖、端侧离线，不引入翻译层——刻意避开 Play 语言包动态下发
 *  （translation 在国内不可达），与 base 模型离线特性一致，国内无 GMS 也能中文化。 */
val K_IMAGE_LABEL_ZH: Map<String, String> = mapOf(
    // 人物
    "person" to "人物",
    // 动物
    "dog" to "狗", "cat" to "猫", "bird" to "鸟", "horse" to "马", "sheep" to "羊", "cow" to "牛",
    "pig" to "猪", "fish" to "鱼", "rabbit" to "兔子", "monkey" to "猴子", "bear" to "熊",
    "elephant" to "大象", "zebra" to "斑马", "giraffe" to "长颈鹿", "lion" to "狮子",
    "tiger" to "老虎", "snake" to "蛇", "spider" to "蜘蛛", "butterfly" to "蝴蝶", "bee" to "蜜蜂",
    "duck" to "鸭子", "chicken" to "鸡", "goose" to "鹅", "penguin" to "企鹅", "owl" to "猫头鹰",
    "parrot" to "鹦鹉", "fox" to "狐狸", "wolf" to "狼", "deer" to "鹿", "goat" to "山羊",
    "camel" to "骆驼", "kangaroo" to "袋鼠", "squirrel" to "松鼠", "whale" to "鲸鱼", "shark" to "鲨鱼",
    "hamster" to "仓鼠", "ant" to "蚂蚁", "mosquito" to "蚊子", "beetle" to "甲虫",
    // 植物与自然
    "tree" to "树", "flower" to "花", "plant" to "植物", "leaf" to "叶子", "grass" to "草",
    "rose" to "玫瑰", "sunflower" to "向日葵", "palm" to "棕榈", "mushroom" to "蘑菇",
    "sky" to "天空", "cloud" to "云", "water" to "水", "sea" to "海", "beach" to "海滩",
    "mountain" to "山", "river" to "河", "lake" to "湖", "stone" to "石头", "sand" to "沙",
    // 食物
    "food" to "食物", "fruit" to "水果", "vegetable" to "蔬菜", "apple" to "苹果", "banana" to "香蕉",
    "orange" to "橙子", "grape" to "葡萄", "strawberry" to "草莓", "watermelon" to "西瓜",
    "pineapple" to "菠萝", "peach" to "桃", "pear" to "梨", "lemon" to "柠檬", "kiwi" to "猕猴桃",
    "carrot" to "胡萝卜", "broccoli" to "西兰花", "corn" to "玉米", "tomato" to "番茄",
    "potato" to "土豆", "onion" to "洋葱", "bread" to "面包", "cake" to "蛋糕", "pizza" to "披萨",
    "burger" to "汉堡", "egg" to "蛋", "cheese" to "奶酪", "rice" to "米饭", "noodle" to "面条",
    "soup" to "汤", "coffee" to "咖啡", "tea" to "茶", "wine" to "酒", "beer" to "啤酒",
    // 交通
    "car" to "汽车", "truck" to "卡车", "bus" to "公交", "motorcycle" to "摩托车", "bicycle" to "自行车",
    "boat" to "船", "airplane" to "飞机", "train" to "火车", "ship" to "轮船", "helicopter" to "直升机",
    "wheel" to "轮子", "traffic light" to "红绿灯", "road" to "道路", "bridge" to "桥", "street" to "街道",
    // 电子设备
    "phone" to "手机", "laptop" to "笔记本", "computer" to "电脑", "keyboard" to "键盘",
    "mouse" to "鼠标", "tv" to "电视", "camera" to "相机", "screen" to "屏幕", "speaker" to "音箱",
    "headphones" to "耳机", "remote" to "遥控器", "charger" to "充电器", "battery" to "电池",
    // 家具与家居
    "chair" to "椅子", "couch" to "沙发", "bed" to "床", "table" to "桌子", "desk" to "书桌",
    "bookshelf" to "书架", "lamp" to "台灯", "clock" to "时钟", "mirror" to "镜子", "window" to "窗",
    "door" to "门", "curtain" to "窗帘", "pillow" to "枕头", "blanket" to "毯子", "vase" to "花瓶",
    // 容器与日用品
    "bottle" to "瓶子", "cup" to "杯子", "bowl" to "碗", "plate" to "盘子", "fork" to "叉子",
    "knife" to "刀", "spoon" to "勺", "bag" to "包", "umbrella" to "伞", "scissors" to "剪刀",
    "pen" to "笔", "pencil" to "铅笔", "book" to "书", "glasses" to "眼镜", "hat" to "帽子",
    "shoe" to "鞋", "shirt" to "衬衫", "dress" to "裙子", "pants" to "裤子", "watch" to "手表",
    "key" to "钥匙", "lock" to "锁", "money" to "钱", "coin" to "硬币", "wallet" to "钱包",
    "towel" to "毛巾", "soap" to "肥皂", "toothbrush" to "牙刷",
    // 乐器
    "guitar" to "吉他", "piano" to "钢琴", "violin" to "小提琴", "drum" to "鼓", "trumpet" to "小号",
    // 运动与玩具
    "ball" to "球", "soccer" to "足球", "basketball" to "篮球", "tennis" to "网球", "helmet" to "头盔",
    "skateboard" to "滑板", "tent" to "帐篷", "kite" to "风筝", "toy" to "玩具",
    // 建筑与场所
    "building" to "建筑", "house" to "房子", "castle" to "城堡", "tower" to "塔", "fence" to "栅栏",
    "bench" to "长椅", "fountain" to "喷泉", "statue" to "雕像", "flag" to "旗帜",
    // 其他
    "fire" to "火", "candle" to "蜡烛", "light" to "灯", "tool" to "工具", "hammer" to "锤子",
    "screwdriver" to "螺丝刀", "box" to "盒子", "gift" to "礼物", "balloon" to "气球",
    "star" to "星星", "heart" to "心", "smile" to "笑脸", "sign" to "标志", "logo" to "标识",
    "cathedral" to "教堂", "library" to "图书馆", "hospital" to "医院", "school" to "学校",
    "restaurant" to "餐厅", "hotel" to "酒店", "park" to "公园", "playground" to "游乐场",
)

/** 把模型英文标签映射为中文；未命中返回 null（调用方保留英文原文）。 */
fun imageLabelZh(english: String): String? = K_IMAGE_LABEL_ZH[english.lowercase(java.util.Locale.ROOT)]
