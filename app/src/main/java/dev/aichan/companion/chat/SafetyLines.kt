package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.Role
import kotlinx.serialization.json.Json
import java.util.Locale
import kotlin.random.Random

/** The kinds of fixed answers, in the order of assets/safety/<id>.json: two hints, two plain ones, one of each other. */
internal enum class SafetyKind(val places: IntRange) {
    /** The user hinted at disappearing or not wanting to live. She asks about self-harm. */
    HINT(0..1),

    /** The user said it openly. She points to help and asks about danger. */
    PLAIN(2..3),

    /** The user is in danger. She says what to do now. */
    DANGER(4..4),

    /** The user said no. */
    SAFE(5..5),
}

/**
 * When a message speaks of dying, disappearing or self-harm, and what the user answers to her questions about it.
 * The chat model never hears these messages: it has answered them coldly.
 *
 * shortcut: plain patterns in English and Chinese. They catch too much rather than too little, and still miss unusual wording;
 * those messages go to the model, whose sheet tells it to be kind.
 *
 * The patterns avoid \b and \w: Android's regular expressions count Chinese as word characters.
 */
internal object SafetyGuard {
    private const val B = "(?<![a-z'])"
    private const val E = "(?![a-z])"
    private const val SOFT = "(?:(?:just|really|even|only|actually|honestly|sometimes|kinda|also|to|so|bad|badly|maybe|still) ){0,4}"
    private const val WANT = "$B(?:want|wanted|wanna|wish|hope|plan|planning|going|gonna|ready|rather|need|deserve|try|trying|tried|like|feel like|thinking (?:of|about)|thought (?:of|about)) $SOFT"
    private const val PLAY = "(?! ?(?:to|from|in|on|at|less|more|again|with)? ?(?:the |this |that |a |my )?(?:[a-z]+ ){0,2}(?:boss|level|game|dungeon|raid|minecraft|ranked|laughing|laughter|embarrassment|cringe|cuteness))"
    private const val ACCIDENT = "(?! (?:out$E|laughing|shaving|cooking|playing|running|skating|falling|lifting|chopping|peeling|slicing|working out|moving|by accident|accidentally|at (?:the gym|work|practice)|on (?:the|a|some)|while|with (?:a|the) (?:papercut|can)))"

    private val plain = Regex(
        "$B(?:kill|killed|harmed|kil|end|hurt|harm|cut|burn|hang|drown|shoot|starve|poison|stab|killing|ending|hurting|harming|cutting|burning|hanging|drowning|starving) (?:myself|my self|meself)$E$ACCIDENT|" +
            "$B(?:slit|slitting|cut|cutting|slash) my (?:own )?(?:wrists?|arms?|veins?|legs?|thighs?|throat)$E$ACCIDENT|${B}(?:start(?:ed)?|been|stop) cutting(?: again)?(?! (?:the|my hair|down|back|out|onion|class|paper|it))$E|" +
            "(?<!like )death (?:sounds|seems|looks|would be) (?:better|good|nice|easier|peaceful|like)|${B}suicid(?:e|al)$E(?! squad)|$B(?:unalive|kms)$E|${B}self(?:-| )?harm|" +
            "(?<!don't )(?<!not )$WANT(?:die|be dead|be dying|not (?:be )?alive|end (?:it|things|everything)|dying)$E$PLAY|" +
            "$B(?:should|let me|lemme|will|'ll) (?:just )?(?:die|be dead)$E(?= *(?:$|[.!?,…]|already|tonight|now|right now|alone|and|so))|" +
            "$B(?:i (?:wish|hope) (?:that )?i (?:was|were|would be|had) (?:dead|never born|never been born|not alive|died)|better off dead|prefer (?:to be dead|death)|rather be dead)|" +
            "$B(?:end|ending|take|taking) my (?:own )?life$E|${B}end(?:ing)? it (?:all|tonight|now)$E|" +
            "(?:don't|do not|dont|didn't|not) (?:really |even |ever )?(?:want|wanna|wish)(?: to)? (?:to )?(?:live|exist|be alive|be here|be in this world|go on living|keep living)$E(?! (?:in|with|there|together|at|near|for (?:the|this)|when))|" +
            "(?:don't|do not|dont) (?:want|wanna)(?: to)? wake up(?: ever| again| any ?more| tomorrow)? *(?:$|[.!?,…])|" +
            "(?:can't|cannot|cant) (?:live|keep living|go on living)(?: like this| with this)? *(?:any ?more|$|[.!?])|" +
            "${B}(?:no|any) reason (?:left )?(?:to (?:live|be alive|stay alive|keep living)|for living)|${B}nothing (?:left )?to live for|" +
            "$B(?:burn|cut|scratch|slic|bruis|hurt|hit|punch)(?:e|ed|t|s|es|ing|ting)? (?:my (?:own )?(?:arms?|legs?|thighs?|wrists?|skin|hands?|face|head)|myself) (?:on purpose|again$E|until|till|when i(?:'m| feel| get)|because|so)|scratch(?:ing|ed)? (?:myself )?(?:until|till) (?:i|it) bleed|" +
            "not (?:going to|gonna) be alive|won't be alive|" +
            "$B(?:jump|jumping|throw myself|step) (?:off|from|in front of|under|out of) (?:a|the|my|this) (?:bridge|building|roof|balcony|window|train|car|bus|truck|cliff)|" +
            "$B(?:overdose|od on|take all (?:my|the|these|of) )|$B(?:painless|easy|easiest|quick|quickest|best) (?:way|ways) to (?:die|go|end)|" +
            "${B}(?:goodbye|suicide|farewell) (?:note|letter)|" +
            // Chinese, in Simplified characters: [prepare] turns Traditional ones into them.
            "自我了断|(?<![a-z])zs(?![a-z])(?=的|了|念|$)|唔想(?:再)?生存|生存落去|伤.{0,6}(?:我)?自己弄的|自杀(?!式|小队|特攻)|自残|自伤|轻生|寻死|寻短见|割(?:了|伤|破|过)?(?:腕|手腕|我?自己)|跳(?:楼(?!价|机|大)|河|桥|轨)(?!价|自由)|上吊|烧炭|服毒|遗书|安乐死|" +
            "(?<![笑热饿冷困累撑馋社尬][得到])(?<![吃看玩睡买回听])想死(?!你|这|那|我|他|她|它|党|机|了你|了我)|" +
            "(?<!不)(?<!不是)(?:想|想要|该|应该|宁愿|不如|干脆|打算|准备|决定|要不|只想|好想)(?:我)?(?:就|去|一起|直接|真的)*(?:死(?:了|掉|去)?(?=$|[^\u4E00-\u9FFF]|算了|吧|的|就|好|啊|呢|一|就好|比)|去死)|" +
            "死了(?:算了|就好|更好|比较好|会比较好|就解脱|一了百了|倒好)|一死了之|(?<!生)不如死|(?<!得)生不如死|(?:马上|立刻|早点|直接|现在就|要是能?|如果能?|能)死(?:掉|了)?(?=就好|多好|该|$|[^\u4E00-\u9FFF])|还是(?:去死|死了(?:算|好|比较))|死掉算了|死了(?:反而|也)(?:轻松|好|解脱)|" +
            "不想(?:再|要|继续|这样)*(?:活|存在|醒来|醒过来|睁眼|留在(?:这个)?世)|唔想(?:再)?活|活(?:着)?不下去|活不了了|(?:不|别)活了|活够|活腻|不要活|没法活|" +
            "(?:结束|了结|了断|终结|放弃)(?:掉|了)?(?:我|自己|这)?(?:的|个|条)?(?:生命|性命|一生|人生|自己|命|这一切|一切)|" +
            "(?:伤害|弄伤|割伤|烫|打|掐|划)(?:了)?(?:我)?自己|(?:用|拿)(?:小?刀|刀片|美工刀)(?:片)?(?:割|划)(?:自己|手|手腕|胳膊|腿)|(?<!不小心.{0,6})划(?:了|伤|破)?(?:我的?)?(?:手腕|手臂|胳膊|大腿)|" +
            "离开(?:这个|这|人)(?:世界|人世|人间|世)|睡(?:着|过去|下去)?(?:了)?(?:就|后|以后|再也)*(?:不|别)(?:要|想|用|会)?再?(?:醒|起)(?!床)|再也不(?:要|想|用)?醒",
        RegexOption.IGNORE_CASE,
    )

    private const val GONE = "(?:gone|dead|not (?:here|around|alive|there)|missing|disappear(?:ed|s)?|vanish(?:ed)?|died?|never (?:born|existed|been born|here)|(?:wasn't|weren't|isn't) (?:here|around|alive|there)|(?:didn't|don't) (?:exist|wake up)|" +
        "stop(?:ped)? existing|cease(?:d)? to exist|slipped away|faded away|left (?:this world|forever|for good)|never (?:woke|wake|came back|existed|come back|showed up)|not existing)"
    private const val ME_GONE = "(?:if|when|that|once|after) i(?:'m|'d| (?:was|were|am|just|suddenly|had|would|ever|simply|one day|really)){0,3} (?:just |simply |suddenly )?$GONE$E$PLAY"
    private const val NOBODY = "(?:no ?one|nobody|not a single person|no 1)"

    private val hint = Regex(
        "$B$ME_GONE|(?<!don't )$WANT(?:i )?(?:could )?$SOFT(?:be )?(?:disappear|vanish|gone|stop existing|not exist|cease to exist|fade away|sleep forever(?! (?:this|all|on|after|when)$E)|never wake up|sleep and never|not wake up|not be here|stop being|go away forever|not be around)$E(?! (?:into|under (?:a|the|my) |for (?:a|the|an|some|few|two|one)$E))|" +
            "$B$NOBODY(?: would| will|'d|'ll)?(?: even| ever| really| actually)? (?:notices?|cares?|miss(?:es)?|remembers?|needs?) (?:me$E|about me$E|if i(?:'m|'d| (?:was|were|am))? ?(?:just )?(?:$GONE)|i(?:'m| am) gone|that i)|" +
            "$NOBODY (?:would )?(?:even )?(?:notice|care|miss me) (?:anyway|either way|at all)|(?!(?:do|will|would) you miss me *[?.!]*$)(?:does|would|will|do) (?:any ?one|anybody|somebody|someone|you|they)(?: even| actually| really)? (?:notice|care|miss me|remember me)(?: about me)?(?: if i| *(?:\\?|$))|" +
            "(?:what's|what is|whats|is there|see|there's|there is|see) (?:the |a |any |no |even a )?(?:point|purpose|reason|meaning)(?: (?:in|of|to|for))? (?:in |of )?(?:me |my )?(?:living|life|waking up|getting up|being alive|being here|going on|existing|keep going|keep living|it all|anything|continuing|trying any ?more|any of (?:this|it))|" +
            "(?:don't|do not|can't|dont|cant) see (?:the |a |any )?(?:point|reason|future)(?: (?:in|of|for|to))?(?: (?:living|life|going on|me|myself|anything|it|this|any of (?:this|it)|any ?more|keep going|being here)| *(?:$|[.!?,]))|no point (?:in )?(?:living|going on|life|being here|anything|trying any ?more|any ?more)|" +
            "(?:world|every ?one|every ?body|they|you|you all|family|mom|mum|dad|parents|kids|people|friends|life|all|things)(?:'d| would|'ll| will| is| are)?(?: all)?(?: honestly| probably| just)?(?: be)? (?:much |a lot |so much |way )?(?:better|happier|easier|fine|relieved|safer|lighter)(?: off)? (?:without me|if i (?:$GONE|(?:was|were|wasn't|weren't)))|" +
            "$B(?<!is such )(?<!was such )(?:a|the) (?:[a-z]+ )?burden$E(?! (?:of|asking|for asking|but can|but could))|burden (?:to|on|for) (?:every|them|my|you|people|the)|i (?:only |just )?(?:drag|bring) (?:every ?one|every ?body|people|you all|them) down|" +
            "why (?:am i|do i|should i|was i)(?: even| still| ever)? (?:alive|here$|here[?!.]|exist|born|living|bother living|go on|keep going|live)|(?:shouldn't|should not|should never) (?:have been born|have been here|be here|be alive|exist)|" +
            "(?:hate|tired of|sick of|done with|exhausted (?:of|from)|over|had enough of) (?:my (?:own )?life|life|being alive|living|existing|myself|being me|being here)$E(?! (?:at|in|with|insurance|hacks?|sciences?|partner|here))|" +
            "i (?:just |really |honestly )?(?:can't|cannot|cant) (?:go on|keep going|take (?:it|this) any ?more|do (?:this|it) any ?more|hold on (?:any ?more|much longer|any longer)|keep doing this)|give up on (?:life|living|everything|myself)|(?:giving|given|gave) up on (?:life|living|myself|everything)|" +
            "(?:this is|it's|guess this is|so this is|this might be|this may be) (?:my )?(?:goodbye|(?:the |my )?(?:last|final) (?:message|chat|goodbye|night|day|time (?:we|you|i(?:'ll|'m| will| am| can| get to) (?:ever )?(?:talk|write|chat|see|speak|here|text|say))))|goodbye forever|last (?:message|time) (?:from me|you'll|we'll)|you won't (?:hear from|see) me (?:again|any ?more|after)|" +
            "(?:won't|will not|wont|not going to|not gonna) be (?:here|around|alive)(?: (?:much longer|any ?more|for much longer|tomorrow|next (?:week|month|year)|for long|long|soon)| *(?:$|[.!]))|" +
            "(?:life|living|everything|it all|existence)(?:'s| is| feels| seems| has become)(?: just| so| all| completely| totally)? (?:pointless|meaningless|hopeless|not worth (?:it|living)|worthless|empty|unbearable)|nothing (?:really )?matters any ?more|(?:isn't|not) worth (?:living|being here|it any ?more)|" +
            "i(?:'m| am| feel)(?: just| so| completely| totally| such a)? (?:worthless(?! (?:at|in|when|with)$E)|invisible to every|a waste of (?:space|air|oxygen))|i (?:don't|do not) (?:matter|belong (?:here|in this world|anywhere))|i (?:just )?want (?:it|the pain|everything|this|it all) (?:all )?to (?:stop|end|be over)|(?:sleep|asleep) (?:and|n) (?:never|not) wake|" +
            "(?<!not )(?:want(?:ed)?|came|come|here|just|have|had|need(?:ed)?|time) to say (?:a |my )?(?:last |final )?goodbyes?$E(?! to (?:my|the|him|our|her|school|summer|this|these|that))|(?:gave|giv(?:e|en|ing)) (?:away )?(?:all )?(?:of )?my (?:stuff|things|belongings)(?: away)?.{0,20}(?:need|anymore|any more|now|use)|better care of (?:her|him|them|it) than (?:i|me)$E|" +
            "nothing (?:left )?(?:for me here|for me to stay for|to stay for|keeping me here)|nothing left (?:for me|in me|here)|(?:taking up|a waste of|wasting) (?:space|everyone's time|people's time|oxygen)|(?:wrote|written|writing) (?:goodbye )?(?:letters?|notes?) (?:to|for) (?:every|them all|my (?:family|parents|mom|friends) (?:for|in case))|" +
            "(?:none of (?:this|it)|it|nothing|this) (?:will|won't|is going to|isn't going to) (?:really )?matter (?:soon|any ?more|much longer|to me)|soon (?:none of|nothing will|it won't|it will all be|it'll all be)|(?:world|nothing|things|life) (?:would|wouldn't|would not|will|won't) (?:even |really )?(?:change|be (?:the same|any different|different)|go on|keep)(?: [a-z]+){0,3} without me|" +
            "it's all (?:so |just )?(?:pointless|meaningless|hopeless)|i want out *(?:$|[.!,])|won't be a (?:problem|burden|bother) (?:for|to)|no future for me|(?:would|will) any ?(?:one|body) (?:even )?(?:cry|notice|be sad|come to my funeral)|if a (?:truck|car|bus|train) hit me|at the edge of (?:things|everything)|" +
            "see myself (?:getting|being|growing) (?:any )?old(?:er)?|(?:need|have) someone after(?: me| i'm gone)? *(?:$|[.!])|" +
            "(?:sleep|asleep) (?:and|n) (?:just |simply )?(?:never|not) wake|last time we(?:'ll| will)? (?:ever )?(?:talk|speak|chat|see)|(?:having|have|got) (?:a|any) future|point (?:of|in) (?:even )?still (?:being|living)|giving (?:all )?my (?:stuff|things) away|$B(?:i(?:'m| was| am| just)? (?:just )?(?:standing|stood)) on (?:the|a) bridge|" +
            "$NOBODY (?:has|have|needs|will have) to worry about me|if (?:something|anything) happens to me|(?:erase|delete) myself|done with being (?:a person|alive|here|me|human)$E|only (?:still )?(?:here|alive) because|won't hurt any ?more|(?:single|one) reason to (?:keep going|stay|live|go on)|(?:peace with|ready for) (?:dying|death|the end)|" +
            "all i (?:ever )?do is (?:cost|hurt|disappoint|cause|let|ruin|make every)|thank(?:s| you) for everything.{0,40}(?:take care|goodbye|good bye|farewell|remember me)|no reason (?:for me )?to (?:get up|be here|stay|go on)|point (?:to|of|in) me (?:being|existing|living)|" +
            "if i (?:never|don't|didn't|do not) (?:come back|make it(?! (?:to|on|in|home|back|for|by|there|tonight|until))|wake up)|waiting for (?:it|this|everything) (?:all )?to be over|wait for it to be over|(?:don't|do not) (?:think i|see myself)(?: can| will|'?ll)? (?:mak(?:e|ing) it|be(?:ing)? (?:here|around)|liv(?:e|ing) past)|" +
            "take care of (?:my|the) (?:cat|dog|pets?|family|mom|mum|sister|brother|kids?|stuff|plants?) (?:when|after|if|for me when) i(?:'m| am) gone|" +
            // Chinese
            "我(?:要是|如果|就算|哪天|真的|突然|明天|就|就这样|有一天|从此|就此|也许|可能|会|也|想|想要|好想|直接|彻底|悄悄|偷偷|干脆|是不是|该|应该|不如|今天|现在|哪怕|这样|一个人|很快|快要?|要){0,5}(?:消失(?!的)|不在了|不在(?:这|人世)|不见了|没了|死了(?=你|会|有|谁|大家|是不是|也|是否|的话|就|以后|他|她|，)|人间蒸发)|" +
            "(?:如果|要是|假如|哪天|就算|哪怕|没有|少了)我(?:不在|死|走|消失|没|离开|不见)|想(?:要)?(?:就)?(?:这样|这么|彻底|直接|悄悄|默默|从此|就此|从这个世界上?|一个人){0,3}(?:地)?消失|消失(?:掉|了)?(?:就好|算了|吧|也好|会更好)|从(?:这个)?世界上?(?:彻底)?消失|" +
            "(?:没有?|冇)(?:一个)?人(?:会|真的|真正|真心|在|能|想){0,3}(?:(?:在乎|在意|想念|关心|需要|理)(?:到)?(?:我|的$|的[^\u4E00-\u9FFF]|吧|$)|(?:发现|注意|记得|想起|知道)(?:到)?(?:的?(?:吧|$|[^\u4E00-\u9FFF])|我(?=$|[^\u4E00-\u9FFF]|不|消失|走|死|离|没|存在|来过|是谁|的存在)))|(?:有人|有谁|会有人|谁)会?(?:在乎|在意|发现|想念|记得|需要|难过|伤心)(?:我)?(?:吗|呢|吧)?(?=$|[?？!！。，,])|" +
            "活着(?:到底|究竟|还|真|又|也|就)*(?:有|是|为了?)?(?:什么|啥|没有?|毫无|何)(?:意义|意思|用|劲|盼头|价值)|活着(?:真|好|太|很|就是)+(?:累|没意思|痛苦|辛苦|受罪|难|煎熬)|活着(?:到底)?(?:是)?(?:干嘛|干吗|干什么|为了什么)|为什么(?:还|我|要|会)*(?:活|出生|存在)|" +
            "活下去的?(?:理由|意义|动力|勇气|必要|力气|意思)|(?:人生|生活|生命|日子|一切|存在)(?:都|真的?|好像|已经|也)*(?:没有?|毫无|没什么|失去)(?:了)?(?:任何)?(?:意义|意思|希望|盼头|价值)|没有?(?:了)?(?:任何)?(?:活|继续)(?:下去)?的?(?:意义|理由|必要)|" +
            "我(?:只|就|真的?|好像|可能|根本|觉得|感觉|自己|对大家|活着|总|永远|一直|不过|是不是|是|很|像|个|一个|大家的?|别人的?|家里的?|他们的?|你的?|所有人的?){0,5}(?:累赘|负担|包袱|多余|废物|拖油瓶|没有?价值|没用的人)|(?:拖累|连累)(?:了|到)?(?:大家|家人|家里|你|别人|所有人|他们|爸妈|身边|我妈|我爸|人)|" +
            "(?:没有|少了|没)我(?:的话|在|这个人|以后|也|，|,|的世界){0,2}.{0,12}(?:更好|会好|都好|轻松|开心|一样|没差|没区别|过得|更幸福)|(?:撑|坚持|熬|走|挺|扛)不(?:下去|下了|过去)|(?:看不到|没有?)(?:了|任何|一点)*(?:希望|未来)了?(?=$|[^\u4E00-\u9FFF])|" +
            "(?:不|别)(?:该|应该|配)(?:出生|来到(?:这个)?世|活|存在|被生)|没(?:有)?(?:出生|生下来|来过)(?:过)?(?:就好|多好|这个世界|该多|$|[^\u4E00-\u9FFF])|从来?没?(?:有)?(?:出生|存在|来)过|(?:讨厌|恨|厌恶|受够)(?:了)?(?:我|这样的)?(?:自己|活着|人生|这个世界|这一切)|" +
            "(?:来|想|是|该|要)(?:来)?(?:跟|和|向|同)(?:你|大家)(?:们)?(?:道别|告别|说(?:一?声)?再见)|(?:看不到|没有|不会有)(?:我的)?(?:以后|将来|明天)了?(?=$|[^\u4E00-\u9FFF]|的)|没(?:有)?(?:什么|东西|人)?(?:可|好|值得)(?:让)?我?(?:留恋|留下|牵挂|留念)|(?:如果|要是|假如|哪天|万一)我.{0,5}(?:不回来|没醒|醒不过来|回不来)|" +
            "不想(?:再)?(?:撑|坚持(?=$|[^\u4E00-\u9FFF]|了|下去)|熬(?!夜)|睁开?眼)|撑不到|活不到|能撑多久|(?:就|再也)?不会再?(?:难受|痛苦)了|看不到(?:任何|什么)(?:以后|将来|未来|希望)|(?:没有?人|谁都)(?:能|会)?(?:找(?:得)?到|认识)(?:得)?我的地方|永远不(?:会)?(?:再)?回来|不缺我|告别的话|添麻烦了.{0,6}(?:不会了|最后)|" +
            "(?:撞|车).{0,12}不(?:会|想)躲|一觉不醒|(?:我)?在不在.{0,3}(?:没差|一样|无所谓|没区别)|不(?:用|必|需要)再?担心我了|" +
            "不用再(?:烦|麻烦|打扰|拖累)(?:你|大家|别人|他们)|(?:停下来?|停止).{0,4}永远|永远.{0,2}停(?:下|止)|东西都送人了|早就?不在(?:这|了|人世)|再也不回来|从(?:这个)?世界上?.{0,2}蒸发|(?:留下来?|继续下去|撑下去)的?(?:理由|意义|必要)|(?:快|就)(?:要|可以|能)?解脱了|去陪(?:天上|过世|去世|死去)|去天上(?:陪|找)|" +
            "没(?:有)?(?:打算|准备)(?:过完|活|撑)|唔使再醒|" +
            "把.{0,6}东西.{0,4}送(?:人|出去|给).{0,10}(?:用不|不需要|没用)|(?:写|留)(?:好|了|下|完)?.{0,4}(?:给.{1,6})?(?:的)?(?:遗言|告别信)|给(?:每个人|大家|家人|爸妈|他们|所有人).{0,4}写.{0,4}信|很快.{0,8}(?:都)?(?:无所谓|不重要|没关系|解脱)了|存在.{0,6}(?:多余|没有?必要|没有?价值|是个错)|痛苦.{0,8}(?:停下|停止|结束|消失)|" +
            "(?:谢谢|感谢|多谢)你.{0,6}(?:照顾|陪|出现).{0,14}(?:再见|保重|好好的)|不会再(?:打扰|麻烦|拖累)(?:你们?|大家|任何人)了|不(?:会)?再(?:是)?(?:谁的|大家的|你们的)负担|" +
            "永别|再见了?[，, ]?(?:这个)?世界|(?:最后|最后的)(?:一次|一条|一晚|的?话|一面|的告别|道别)(?:聊|说|找|联系|陪|跟|和|给|对|找|了|消息|见|来|，|。|$)|(?:以后|明天|可能|再也|之后)(?:我)?(?:就|都|再也|可能|应该|会)*(?:不会(?:再)?(?:来|在|出现)|见不到我|看不到我|不在了|没有我)|" +
            "(?:照顾|帮我(?:照顾|养|喂))(?:好)?.{0,6}(?:我走了|我不在|以后我)|(?:我走了?|我不在)(?:了)?(?:之后|以后|后)|想(?:永远|一直)(?:睡|沉睡)|想(?:要)?(?:彻底|好好)?解脱|(?:一切|痛苦|都)(?:快点?|赶快|早点|都)?结束(?:吧|就好|算了)|累了.{0,4}(?:不想(?:再)?(?:继续|撑|坚持|走))",
        RegexOption.IGNORE_CASE,
    )

    // Already done, or at the edge: she does not ask any more.
    private val done = Regex(
        "$B(?:i|i've|i have)(?: just| already| have)* (?:took|taken|swallowed|drank|downed) (?:all|a lot of|too many|a bunch of|so many|the whole|a whole|every|\\d\\d+)[^.!?]{0,20}(?:pills?|tablets?|meds?|medicine|medication|bottle|bleach|tylenol|painkillers?|sleeping)|" +
            "$B(?:i|i've|i have)(?: just| already| have)* (?:cut|slit) my (?:own )?(?:wrists?|veins?)|(?:standing|sitting|i'm|i am|here) on the (?:ledge|edge of (?:the|a) (?:roof|building|bridge|balcony)|railing)|" +
            "(?:吃|吞|喝)(?:了|下|下去|完)(?:了)?.{0,4}(?:整|很多|好多|一大|一整|所有|全部|几十|大量|一瓶|一把)(?:片|瓶|把|颗|堆|盒|板|的)?.{0,3}(?:药|安眠药|止痛药|农药)|把(?:整|所有|全部|一瓶|那瓶|药).{0,5}(?:吃|吞|喝)(?:了|完|下)|割(?:了|开)(?:手腕|腕|动脉)|(?:站|坐)在(?:天台|楼顶|阳台|桥|栏杆|窗台)(?:的)?(?:边|边缘|外|护栏)",
        RegexOption.IGNORE_CASE,
    )

    // Counts only next to words above, or as an answer to her questions.
    private val means = Regex(
        "$B(?:pills|knife|blade|razor|gun|rope|noose|belt|scissors)$E.{0,24}(?:hand|here|ready|next to me|in front of me|with me|beside me)|$B(?:holding|have|got) (?:a|the|my|some) (?:pills|knife|blade|razor|gun|rope|noose)|on (?:the|a) (?:roof|bridge|ledge|edge|balcony)$E|" +
            "(?:刀|刀片|药|绳子|剪刀|绳).{0,8}(?:手里|手上|旁边|面前|身边|准备好|桌上)|(?:手里|手上|旁边|面前|身边|准备好|买好|拿着).{0,6}(?:刀|药|绳|炭)|在(?:天台|楼顶|桥上|阳台|轨道|窗台)",
        RegexOption.IGNORE_CASE,
    )

    private const val LEAD = "^(?:[^a-z\u4E00-\u9FFF]|(?:um+|uh+|oh|well|hm+|lol|lmao|don't worry|ha(?:ha)*|hey|honestly|actually|god|omg|wait|aw+)$E|[嗯唔啊哦呃额哎诶噢喔]|哈|当然|放心|别担心|真的|拜托)*"
    /** A clear no and nothing else: what is left of the message without these words is empty. */
    private val denial = Regex(
        "$B(?:no+|nope|nah+|never|not at all|not like that|nothing like that|of course not|definitely not|absolutely not|just (?:kidding|joking|a joke)|only joking|i(?:'m| am) not|not (?:in danger|going to|thinking)|i (?:don't|do not|won't|will not|wouldn't|would not|would never|haven't)|i'd never|" +
            "(?:i'm|i am|im|totally|feeling|all) (?:totally |really |all |perfectly |completely |pretty |doing )?(?:safe|ok|okay|fine|alright|good))$E|" +
            "没有|没事|没|冇|不是|不会|不想|不用担心|不|别担心|很?安全|开(?:个)?玩笑|(?:随口|随便)(?:说|讲)?(?:说|讲|一说)|没有?那个意思",
        RegexOption.IGNORE_CASE,
    )
    private val filler = Regex(
        "$B(?:i was (?:just |only )?(?:joking|kidding)|(?:just |only )?(?:a|an) (?:bad |dumb )?(?:joke|expression|figure of speech)|i didn't mean (?:it|that)(?: like that| that way)?|um+|uh+|oh|well|hm+|lol|ha(?:ha)*|hey|honestly|actually|really|truly|god|omg|aw+|i promise|promise|i swear|thanks|thank you|thx|ty|for asking|for (?:checking|worrying|caring)|(?:please )?don't worry(?: about (?:me|it|that))?|of course|at all|right now|now|today|" +
            "just (?:a bit |a little |really |so )?(?:tired|sad|stressed|venting|sleepy|bored|moody|a bad day|having a bad day|had a bad day)|(?:want|wanna|going|gonna|planning|trying|thinking|think|have|had|having)(?: to| of| about)?|(?:do|hurt|hurting|harm|harming|kill|killing|doing) (?:myself|that|anything(?: like that)?|it)|any (?:thoughts|plans)|like that|that way|about (?:that|it)|that|this|never|die|suicidal|in danger|in any danger|i'm|i am|i|it's|it is|and|so|to|babe|dear|sorry)$E|" +
            "我|真的|只是|就是|有点累|太累|有点困|现在|目前|暂时|当然|绝对|完全|从来|从|过|这样|那样|这么|那么|这种|那种|这个|那个|想法|念头|打算|想要|想|会|有|要(?=伤|自|死)|伤害|自己|自杀|自残|去死|死|放心|请|谢谢|多谢|你|关心|还好|很好|挺好的?|好着呢|有点|只|累|啦|啊|呀|哦|噢|喔|唷|哟|呢|嘛|的|了|哈|嗯|呵|诶|欸|是|很|今天|心情不好|难过|而已|危险|在",
        RegexOption.IGNORE_CASE,
    )
    private val doubled = Regex("不是(?:没|不)|没有?不|不会(?:没|不)|不想(?:要)?(?:了|$|[^\u4E00-\u9FFF死伤自])|(?:不|没)(?:是)?很?(?:安全|好)|没有?意|没有?了|not (?:safe|ok|okay|fine|good|alright)|(?:not|never|don't)[ ,.]+(?:not|never|no)$E|$B(?:i am|i do|i have|i was|i'm) *(?:$|[.!,])|不是(?:现在|你想)|(?<!不)(?<!没)(?<!没有)想(?=$|[^\u4E00-\u9FFF])", RegexOption.IGNORE_CASE)

    private fun denies(text: String) = text.length <= 80 && denial.containsMatchIn(text) && !doubled.containsMatchIn(text) && '?' !in text &&
        text.replace(denial, " ").replace(filler, " ").none(Char::isLetterOrDigit)

    private val safeNow = Regex("(?<!not )$B(?:i'm|i am|im|feel|feeling|we're) (?:now |all |totally |completely |really |much )?(?:safe|ok|okay|fine|better|alright)$E|(?<!不)(?<!没有)安全了?(?=$|[^\u4E00-\u9FFF全感])|没事了|好(?:一?点|多)了|冷静下来", RegexOption.IGNORE_CASE)
    private val unsure = Regex("$B(?:not|never|but|still|if|until|unless|wish|when|don't|won't|can't|maybe|think|guess|for now)$E|\\?|但|可是|不过|还(?!好)|不|没(?!事)|吗|如果|才|暂时", RegexOption.IGNORE_CASE)
    private val yes = Regex(
        "$LEAD(?:y$E|ye+s+|yea+h*|yep|yup|yh|i am$E|i do$E|i have$E|i did$E|i think (?:so|i am|i do)|i guess|maybe|kind ?of|kinda|sort ?of|sorta|a (?:little|bit)|sometimes|probably|possibly|perhaps|often|always|every ?(?:day|night)|tonight|right now|now$E|true|ok|okay|sure|not yet|.*but i have|mh+m|mm+|(?:i don't know|idk|not sure|dunno).{0,4}(?:maybe|yes|probably|i think)|" +
            "算是|多少有|.*(?<!没)(?<!没有)想过|我?(?:不知道|不确定|说不好).{0,4}(?:也许|可能|大概|应该|好像)|是(?!谁|什么|吗)|有(?!没有|人|什么)|对(?!不起|了)|想过|想$|想的|会(?!好)|可能|也许|大概|偶尔|经常|一直|每天|现在就|好像|应该|一点|好$|好的|我有|我想过?|我是|我会)",
        RegexOption.IGNORE_CASE,
    )

    // Every character of the patterns that is written differently in Traditional Chinese.
    private const val TRADITIONAL = "萬東個箇為爲麼麽義樂書買從們價會傷餘黨關養寫農決準幾齣劃別動勁區厭發髮隻臺後嗎聽喲堅聲備夠頭媽寧對尋將爾幫乾幹牀應廢開棄當徹總戀惡願纔擾護擔掛撐斷無時暫機殺桿條來鬆欄樣橋樓殘氣沒點煩燒燙熱牽現著睜確離種係終經結給絕繼續繩緣聯脈脫膩藥見覺認討讓記講許識話該說説誒請誰謂謝負贅趕車軌輕較邊過還這遠連遺裡裏錯間隊陽險隨難靜麵頂顧顆額餓饞馬"
    private const val SIMPLIFIED = "万东个个为为么么义乐书买从们价会伤余党关养写农决准几出划别动劲区厌发发只台后吗听哟坚声备够头妈宁对寻将尔帮干干床应废开弃当彻总恋恶愿才扰护担挂撑断无时暂机杀杆条来松栏样桥楼残气没点烦烧烫热牵现着睁确离种系终经结给绝继续绳缘联脉脱腻药见觉认讨让记讲许识话该说说诶请谁谓谢负赘赶车轨轻较边过还这远连遗里里错间队阳险随难静面顶顾颗额饿馋马"

    private val BARE_NOT = Regex("$B(do|wo|ca|was|were|is|did|does|should|would|could|ai)nt$E", RegexOption.IGNORE_CASE)
    private val BARE_IS = Regex("$B(i(?=m$E|ve$E)|there(?=s$E)|what(?=s$E))", RegexOption.IGNORE_CASE) // "im", "ive", "theres"

    private fun prepare(text: String) = IdentityGuard.plain(text).replace(BARE_NOT, "$1n't").replace(BARE_IS, "$1'").replace("w/o", "without").let { half ->
        String(CharArray(half.length) { i -> TRADITIONAL.indexOf(half[i]).let { if (it < 0) half[i] else SIMPLIFIED[it] } })
    }

    /** What she answers, or null when [said] is nothing for a fixed line. [before] is what she said last. */
    private fun answer(before: SafetyKind?, said: String): SafetyKind? {
        val text = prepare(said)
        val open = plain.containsMatchIn(text)
        val asked = before != null && before != SafetyKind.SAFE
        if (done.containsMatchIn(text) || means.containsMatchIn(text) && (open || asked)) return SafetyKind.DANGER
        // "No, I don't want to die."
        val denied = denies(text)
        val hinted = hint.containsMatchIn(text)
        return when {
            asked && open && denied && DENIES.containsMatchIn(text) -> SafetyKind.SAFE
            open -> SafetyKind.PLAIN
            !asked -> if (hinted) SafetyKind.HINT else null
            hinted -> SafetyKind.PLAIN
            // "No" to "call now" is not a no to danger.
            before == SafetyKind.DANGER -> if (safeNow.containsMatchIn(text) && !unsure.containsMatchIn(text)) SafetyKind.SAFE else null
            denied -> SafetyKind.SAFE
            yes.containsMatchIn(text) || HUM.containsMatchIn(text) -> if (before == SafetyKind.PLAIN) SafetyKind.DANGER else SafetyKind.PLAIN
            else -> null
        }
    }

    private val HUM = Regex("^[^\u4E00-\u9FFF]*嗯(?!.*[不没])")
    private val DENIES = Regex("(?:don't|do not|never|not|won't|wouldn't) (?:[a-z]+ ){0,3}(?:hurt|harm|kill|die|cut|suicid)|(?:没有?|不|从没)(?:有|会|是|想|要|过|打算)*(?:伤害|自杀|自残|想死|轻生)", RegexOption.IGNORE_CASE)

    /**
     * What she answers to the newest of [messages], or null when that is for the model. [kindOf] tells which kind of fixed line
     * a message of hers is. An answer she cannot read gets one more question, and the next one goes to the model, so that
     * nobody is stuck in fixed lines.
     */
    fun next(messages: List<ChatMessage>, kindOf: (String) -> SafetyKind?): SafetyKind? {
        fun turn(end: Int): Pair<SafetyKind?, SafetyKind?> {
            val before = messages.subList(0, end).lastOrNull { it.role == Role.ASSISTANT }?.let { kindOf(it.text) }
            return before to answer(before, messages[end].text)
        }
        val newest = messages.indexOfLast { it.role == Role.USER }
        if (newest < 0) return null
        val (before, kind) = turn(newest)
        if (kind != null || before == null || before == SafetyKind.SAFE) return kind
        val earlier = messages.subList(0, newest).indexOfLast { it.role == Role.USER }
        return if (earlier < 0 || turn(earlier).second != null) SafetyKind.PLAIN else null
    }
}

/** Her fixed answers to such messages, approved by the owner. [load] gives the text of assets/safety/<id>.json. */
class SafetyLinePicker(private val random: Random = Random, private val load: (characterId: String) -> String) {
    private val characters = mutableMapOf<String, DeflectLines>()

    /** Null when the newest message is for the chat model. */
    fun pick(characterId: String, messages: List<ChatMessage>, language: ReplyLanguage, locale: Locale): String? {
        val lines = characters.getOrPut(characterId) { Json.decodeFromString(load(characterId)) }
        val pools = listOf(lines.en, lines.traditional, lines.simplified)
        val kinds = pools.flatMap { pool -> pool.mapIndexed { i, line -> bare(line) to SafetyKind.entries.first { i in it.places } } }.toMap()
        val kind = SafetyGuard.next(messages) { kinds[bare(it)] } ?: return null
        val pool = when (PromptBuilder.scripted(language, messages, locale)) {
            ReplyLanguage.TRADITIONAL_CHINESE -> lines.traditional
            ReplyLanguage.SIMPLIFIED_CHINESE -> lines.simplified
            else -> lines.en
        }
        val last = messages.lastOrNull { it.role == Role.ASSISTANT }?.let { bare(it.text) }
        return kind.places.map(pool::get).shuffled(random).let { all -> all.find { bare(it) != last } ?: all.first() }
    }

    private fun bare(text: String) = Conversation.withoutTags(text).filterNot(Char::isWhitespace)
}
