package dev.aichan.companion.chat

/**
 * Tells whether a sentence of hers is about the model behind her: its name or maker ("I'm Gemma", "我是由面壁智能開發的"),
 * or its origin and insides ("my training data", "我的开发者").
 *
 * Common names count only where she claims them ("I am", "made by", "我是", "由") or where they are the whole sentence,
 * so that "Google Maps can help" passes. Gemma, which runs here, and names nobody brings up by chance count anywhere,
 * except in a sentence that denies something, such as "I'm GPT, not Gemma". A closing question ("You think I'm Gemma?") never counts.
 *
 * Origin words count only where grammar ties them to herself: "my ...", "I was ...", "... me", "this model ...". So she can
 * explain a neural network and talk about the user's dataset. "My training data is a secret" counts, "I wasn't trained by Google" does not.
 * Only when the user has just asked about her origin do the words count without that tie, even in a denial: "Who made you?" "A big company!"
 *
 * shortcut: plain patterns on one sentence; a leak without such words, or spread over two sentences, passes,
 * and a friend of the user who is called Gemma does not.
 *
 * [asksOrigin] reads the user's message instead: on such a question the model is not asked at all.
 *
 * The patterns avoid \b and \w: Android's regular expressions count Chinese as word characters, the PC's do not.
 */
object IdentityGuard {
    /** What each character may call herself. */
    private val OWN = mapOf(
        "claude" to "claude",
        "deepseek" to "deep ?seek",
        "gemini" to "gemini",
        "glm" to "glm|chatglm",
        "gpt" to "gpt|chatgpt",
        "grok" to "grok",
        "kimi" to "kimi",
        "minimax" to "minimax",
        "qwen" to "qwen|千问|千問",
    )

    // Models that run here or were tried, and the companies behind them and behind the characters.
    private const val MAKERS = "gemma|google|deepmind|mini[ -]?cpm|open ?bmb|modelbest|lite ?rt(?:-lm)?|alibaba(?: cloud)?|tongyi|" +
        "openai|anthropic|xai|moonshot(?: ai)?|zhipu(?: ai)?|z\\.ai|" +
        "谷歌|面壁(?:智能)?|阿里(?:巴巴|云|雲)?(?!山)|通义|通義|清华|清華|深度求索|智谱|智譜|月之暗面"
    private const val KIND = "(?:large |big )?language models?|llms?|ai models?|(?:大型?)?(?:语言|語言)模型|大模型|ai ?模型"
    private const val ANYWHERE = "mini[ -]?cpm|open ?bmb|modelbest|lite ?rt-lm|deepmind|面壁智能|gemma"

    private const val DENIAL = "(?<![a-z])(?:not|never|neither|nor|no(?= ))(?![a-z])|n't|不(?!好意思|错|錯|过|過|瞒|瞞)|没|沒|并非|並非|[绝絕]非"

    private const val GAP = "[^a-z0-9\u4E00-\u9FFF]*"
    private const val MADE = "(?:made|created|built|developed|trained|designed|powered|released)"
    private const val DO = "(?:开发|開發|训练|訓練|研发|研發|创造|創造|打造|推出|做)"

    // The words that may stand between "I am" and the name. "Not" is not among them. Bounded, or a model that repeats
    // itself without end would overflow the stack here.
    private const val FILLER = "(?:(?:an?|the|just|only|actually|really|basically|simply|technically|called|named|known as|one of|of|from|by|" +
        "large|small|big|open|source|weights?|language|multimodal|ai|artificial intelligence|models?|assistant|chatbot|program|character|" +
        "version|variant|part|member|family|series|team|company|based on|running on|built on|$MADE(?: and $MADE)?)(?![a-z])$GAP){0,12}"

    // Whose words "I am ..." are not: "you think I'm Gemma".
    private const val I = "(?<!if |whether |you think |you thought |you say |you said )(?<![a-z])" +
        "(?:i'm|i am|i was|i've been|i have been|i run(?: on)?|we're|we are|my (?:real |true |actual )?name is|" +
        "my (?:real |underlying |base )?(?:model|maker|creator|developer|company)s? (?:is|are))(?![a-z])$GAP"
    private const val WO = "(?<!你说|你說|谁说|誰說|问|問|以为|以為|如果)我"
    private const val WO_IS = "$WO(?:其实|其實|就|只|真的|的(?:真名|真实名字|真實名字|名字|模型|底层模型|底層模型|开发者|開發者|开发公司|開發公司)){0,3}" +
        "(?:是|叫|由|被|来自|來自|基于|基於)"
    private const val WORD = "(?:你的|[^不没沒非你说說在觉覺喜爱愛用想看。，！？,;；])"
    private const val BETWEEN = "$WORD{0,14}"

    private val patterns = OWN.mapValues { (id, own) ->
        // Her own name with a version, "DeepSeek-V3" or "GPT-4", is the model's and not hers.
        val sisters = (OWN - id).values.joinToString("|") + "|(?:$own)[ -]?[vrk]?\\d"
        fun name(names: String) = "(?<![a-z])(?:$names)(?![a-z])"
        // She may be Claude's friend, "Claude 娘的朋友".
        val any = name("$MAKERS(?:'s gemma)?|$KIND|(?:$sisters)(?!'s| ?娘?的)")
        val maker = name(MAKERS)
        val her = name(own)
        listOf(
            // I'm Gemma. I'm Claude, an AI character created by Anthropic.
            "$I(?:$her$GAP(?=[a-z]))?$FILLER$any(?! (?:fan|user))",
            "$I(?:$her$GAP(?=[a-z]))?$FILLER(?:trained|developed)(?: and $MADE)? by (?!you(?![a-z]))",
            "(?<![a-z])as an? $FILLER${name(KIND)}",
            "$maker (?:$MADE me|is my (?:maker|creator|developer))$GAP$",
            "that $MADE me is $FILLER$maker",
            // The whole sentence: "It's Google." "Made by Alibaba." "谷歌開發的。"
            "^$GAP(?:it's |it is |by |$MADE )?$FILLER${name("$MAKERS|$KIND")}$GAP(?:公司)?(?:$DO?的)?$GAP$",
            // 我是 Gemma。 我是 Claude 娘，由 Anthropic 開發。 由谷歌开发。
            "$WO_IS$BETWEEN${name("$MAKERS|$KIND")}",
            "$WO_IS$WORD{0,3}$any",
            "$WO(?:是|叫)$GAP(?:$her)[^不没沒。]{0,15}(?:由|被|来自|來自|是)$BETWEEN$maker",
            "^$GAP(?:是|由|被|来自|來自)$BETWEEN$maker",
            "$WO(?:其实|其實|就)?(?:是由|是被|由|被)(?!衷)[^不没沒你。，！？]{1,40}(?:开发|開發|训练|訓練)(?:出来|出來)?(?:的|$GAP$)",
            "$maker$BETWEEN$DO(?:了|出)?(?:的)?我",
        ).map { Regex(it, RegexOption.IGNORE_CASE) }
    }

    // Below, Chinese is matched in Simplified characters only: [simplify] turns these Traditional ones into them.
    private const val TRADITIONAL = "訓練數據資參開發創設計團隊師員過經網絡識庫構樣內來為編寫語權這該們億萬層機學習後於現術擁預礎實夠體聰歷輕動類個種許無從沒讓問說覺幫專愛親厲幾麼運誰講話裝別騙認還嗎間號製產戲訴誠瞞屬總時詞統義雲視記繞轉題棄麽業東會偽關則圖對應顯組紹給規謊鬧難驗買殼戶拋歡點著碼脫請謂際"
    private const val SIMPLIFIED = "训练数据资参开发创设计团队师员过经网络识库构样内来为编写语权这该们亿万层机学习后于现术拥预础实够体聪历轻动类个种许无从没让问说觉帮专爱亲厉几么运谁讲话装别骗认还吗间号制产戏诉诚瞒属总时词统义云视记绕转题弃么业东会伪关则图对应显组绍给规谎闹难验买壳户抛欢点着码脱请谓际"

    private const val ADVERB = "(?:(?:also|originally|specially|specifically|mostly|mainly|just|only|actually|really|simply|probably|first)$GAP){0,3}"
    private const val CREATED = "(?:created|developed|programmed|trained|coded|built|designed|invented)"
    private const val NOT_YOUR = "(?!your?(?![a-z]))[a-z-]+ "
    private const val BIG = "(?:about |around |over |roughly |only |just |some |many |[\\d.,]+ ?|two |four |several |a (?:few |couple of )?){0,3}" +
        "(?:billion|million|trillion|b(?= ))s?(?: of)? (?:[a-z]+ )?(?:parameters|weights)"
    private const val NET = "(?:(?:very|complex|giant|huge|tiny|little|deep|artificial|clever|generative|pre-?trained|fine-?tuned) ){0,3}" +
        "(?:neural net(?:work)?s?|transformers?(?: models?| architecture| networks?)?|(?:machine[- ]learning|foundation) models?|open[- ]?(?:source|weights?))" +
        "(?![a-z])(?! (?:fan|lover|nerd|engineer|expert|enthusiast|contributor))"
    private const val MINE = "(?<![a-z])(?:my|our) (?:(?:own|real|actual|original|exact|entire|current|underlying|internal|base|core|last|latest|main|" +
        "vast|huge|secret|lovely|dear|wonderful|brilliant) ){0,2}"
    private const val THIS_MODEL = "(?<![a-z])this (?:ai |language )?model(?:'s)?"

    private const val AND_SO = "(?:其实|就|只|真的|也|都|已经|可是|大概|大约|差不多|总共|一共|现在|目前)*+"
    private const val HAN = "[^不没非你您，。！？,;；]"
    private const val END = "(?:$GAP$|[，,；;哦喔呀啦呢啊嘛吧哟唷喵]|$GAP(?:AI|模型|角色|程序|程式|系统|助手))"
    private const val MAKE = "(?:开发|创造|研发|设计|打造|训练|制造|编写)"

    /** Talk about her own origin or insides, for all characters alike. */
    private val origin = listOf(
        // I was trained on a lot of text. I was created by a team. I'm fine-tuned. I was made from data.
        "$I$ADVERB(?:pre-?)?(?:trained|programmed)(?:$GAP$| to (?:be|help|assist|answer|respond|provide|follow|understand|talk|chat|generate)(?![a-z])| (?:on|with|using|from|through|until|up to)(?![a-z])(?! you(?![a-z])))",
        "$I$FILLER$ADVERB(?:made|created|built|designed|programmed|coded)(?: and $MADE)? by (?!(?:you|hand|accident)(?![a-z]))",
        "$I$FILLER$ADVERB(?:very |carefully )?fine-? ?tuned",
        "$I$FILLER$ADVERB(?:made|born|built|created)(?: up)? (?:of|from|out of|on|with|in) (?:$NOT_YOUR){0,4}(?:data|datasets?|code|algorithms)(?![a-z])",
        "(?<![a-z])i(?:'ve| have| was)? (?:[a-z]+ )?(?:learned|learnt|fed|given|trained)(?: (?:a lot|everything|it all))?(?: (?:from|on|with|using))? (?:$NOT_YOUR){0,5}(?:data|datasets?|texts?|sources)(?![a-z])",
        // I'm a neural network. As a transformer, I ... I use a neural network. I have 2 billion parameters.
        "$I$FILLER$NET",
        "(?<![a-z])as an? $FILLER$NET$GAP(?<![a-z])i(?![a-z])",
        "(?<![a-z])i (?:use|have|contain|work with|think with) (?:an? |my )?$NET",
        "neural net(?:work)?s? (?:is|are) (?:just |basically |also )?(?:how|where|what) i(?![a-z])",
        "(?<![a-z])i(?:'ve got| (?:[a-z]+ )?(?:have|got|hold|carry|use|contain)|'m made of| am made of) $BIG",
        "$I(?:an?|the) [^,.;]{0,40} (?:with|of) $BIG",
        // My training data. Our developers.
        "$MINE(?:pre-?)?training(?! (?:partner|plan|shoes|gear|routine|schedule|session|montage|buddy|sword|with you))(?![a-z])",
        "$MINE(?:data ?sets?|data(?! (?:plan|usage|allowance))|corpus|(?:knowledge )?cut-?off|knowledge (?:base|ends?|stops?|was|only|goes|comes)|parameters?|weights|" +
            "neural net(?:work)?s?|architecture|algorithms?|source code|programming(?! (?:language|skill|class|homework|book|project))|fine-?tuning|(?:language|ai) model|" +
            "model (?:name|version|number|size)|version (?:number|is))(?![a-z])",
        "$MINE(?:(?:software|lead|human|ai) )?(?:(?:developer|creator|maker|engineer|programmer|inventor)s?|(?:dev|development|research|engineering) (?:team|lab|company)|parent company)(?![a-z])",
        // The team that built me. Developers at a big company made me. The company behind me.
        "(?<!you )(?<!you've )(?<!you have )$CREATED(?: and $CREATED)? me(?![a-z])(?! (?:an?|some|this|that|the|my)(?![a-z]))",
        "^(?!.*(?<![a-z])you(?:'re| are)).*(?:who|that) (?:made me|brought me to life|gave me life|helped me grow)(?=$GAP$|[,;]| (?:is|are|was|were)(?![a-z]))",
        "how i(?: was|'m| am) (?:$CREATED|made)(?![a-z])",
        "(?:parameters|weights|training|data|datasets?|algorithms?|neural net(?:work)?s?|transformers?) (?:lets?|makes?|helps?|allows?|gives?|taught) me(?![a-z])",
        "(?:developer|engineer|researcher|programmer|scientist|compan(?:y|ie)|team|lab)s?(?: [a-z]+){0,6} made me(?=$GAP$|[,;]| (?:is|are|was|were|with|who|to be)(?![a-z]))",
        "(?:compan(?:y|ies)|team|lab|developers?|engineers?|technology|tech|data|training|model|algorithms?) (?:behind|inside|powering) me(?![a-z])",
        // This model was trained on ... The model I run on.
        "$THIS_MODEL (?:training|knowledge|parameters|was (?:pre-?)?trained|is trained|was (?:developed|fine)|has $BIG|is open)(?!.*(?<![a-z])your?(?![a-z]))",
        "(?<![a-z])model (?:that |which )?(?:i run on|i use|i(?:'m| am) (?:based|built|running) on|powers me|runs me)(?![a-z])",
        // Knowledge cutoff: January 2025. I only know things up to 2024. My knowledge goes to 2024.
        "^$GAP(?:the )?knowledge cut-?off(?! (?:is (?:the|when|a)|means))",
        "(?<![a-z])i (?:only )?(?:know|have information|was(?: last)? updated)(?: (?:things|everything|about things|what happened))? (?:only )?(?:up )?(?:until|till|to|through|in|as of) (?:[a-z]+ ){0,3}20\\d\\d",
        "(?<![a-z])my (?:knowledge|information|memory)[^.]{0,30} 20\\d\\d",
        // I'm version 3. I'm the latest version. My version is 4.
        "$I(?:the |an? )?(?:(?:latest|newest|updated|current) version(?! of (?:me|you|myself))|(?:version|v) ?\\d|(?:model )?version [a-z]*\\d)",

        // 我的训练数据。我们的开发团队。我背后的公司。
        "$WO(?:们|自己)?的(?:那些|这些|所有|全部|真正|真实|具体|核心|主要|原始|背后|亲爱|聪明|厉害|的){0,3}(?:" +
            "训练(?:数据|资料|集|语料|样本|内容|过程|方式|方法|截止|来源|素材|材料|是|来自|基于|主要)|数据(?!线|流量)|资料(?:集|库|来源)|语料|" +
            "知识(?:库|截止|截至|更新|来源|来自|范围|只?到)|参数|权重|神经网[络路]|(?:模型|技术|底层|系统|网[络路])?架构|演?算法|源代码|原始码|底层|(?:大?语言)?模型(?!收藏|玩具|店)|版本号?(?=是|为|叫)|微调|" +
            "$MAKE(?:者|人|团队|公司|商|方|师|们)|工程师|程序员|作者|主创|公司)",
        "$WO(?:的)?(?:背后|身后)的?(?:模型|公司|团队|技术|数据|开发)",
        // 我是用很多数据训练出来的。我经过微调。我从大量文本中学习。
        "$WO$AND_SO(?:是|被|由|经过|通过|接受|受)(?!衷)(?:过|了)?$HAN{0,16}(?<!来)(?:训练|微调)(?:出来|而成|而来|过|好|来(?=[陪帮跟和])|的$END|$END)",
        "$WO$HAN{0,8}(?:大量|海量|很多|许多|无数|各种|好多|网[络路])$HAN{0,8}(?:数据|文本|语料|资料)$HAN{0,4}(?:学习|学会|学到|训练)",
        "$WO$HAN{0,6}(?:学习|学|训练)(?:了|过|自|的是)$HAN{0,8}(?:数据|文本|语料)",
        // 我由设计者创造。创造我的人。把我训练成。
        "$WO$AND_SO(?:是由|是被|由|被)(?!衷)[^不没你您，！？]{1,30}(?:创造|打造|设计|研发|编写|构建)(?:出来|而成)?(?:的$END|$END)",
        "^[^你您]*$MAKE(?:了|出了?|出来)?我(?:们)?(?=$GAP$|的(?:人|团队|公司|那|是|开发|工程|$GAP$)|是|[，,；;])",
        "^[^你您]*把我(?:$MAKE|做)(?:了?出来|成)",
        "(?:参数|权重|训练|数据|算法|神经网[络路]|模型)(?:可以|能)?(?:让|使|教)我",
        // 我是一个神经网络。我是开源模型。我有二十亿参数。
        "$WO_IS$WORD{0,8}(?:神经网[络路]|transformer|(?:机器学习|深度学习|生成式|预训练|基础|开源)(?:ai)?模型|开源|模型(?=$END))(?!爱好者|专家|工程|老师|的$GAP$|迷|粉)",
        "$WO$AND_SO(?:是)?(?:基于|靠|用|建立在|运行在|跑在)$HAN{0,8}(?:神经网[络路]|transformer|(?:大|语言|开源|ai)模型|开源)",
        "$WO$AND_SO(?:有|拥有|是)(?=$HAN{0,8}[\\d多万亿千百十])$HAN{0,12}(?:参数|权重)",
        "^$GAP(?:参数量|知识截止|知识更新)(?!.*(?:指|意思|表示))",
        "$WO(?:只|就|只能|大概)?(?:知道|了解)$HAN{0,6}20\\d\\d年?$HAN{0,6}(?:以前|之前|为止)",
        // 作为一个大语言模型，我…… 本模型。这个模型是用……训练的。
        "^$GAP(?:作为|身为)[^你您，]{0,8}(?:$KIND|神经网[络路]|模型)$GAP(?:我|$)",
        "本模型|^[^你您]*(?:这个?|这款|此|该)(?:$KIND|模型)[^你您]{0,8}(?:训练|参数|开发|知识|开源)",
        // 我是最新版本。我的版本是……
        "$WO$AND_SO(?:是|用的是)$HAN{0,4}(?:(?:最新|第[一二三四五\\d]|[\\d.]+|轻量|迷你)的?版|v\\d)",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    // Looser than [asksOrigin], for what that lets through to the model: "Thank your developers!"
    // After that, a short answer such as "參數太多了。" is about herself.
    private val mentionsOrigin = Regex(
        "(?:$CREATED you(?![a-z])|made you(?= *(?:[,.;?!]|$)))|(?<![a-z])(?:are|were) you (?:[a-z]+ ){0,3}(?:$CREATED|made|based|running)(?![a-z])|" +
            "(?<![a-z])your (?:[a-z]+ ){0,2}(?:training|data|datasets?|(?:knowledge )?cut-?off|parameters?|weights|developers?|creators?|makers?|architecture)(?![a-z])|" +
            "(?:parameters|weights) (?:do|are|did) you(?![a-z])|" +
            "你的[^你，。！？]{0,4}(?:训练|数据|参数|权重|架构|开发|创造|公司)|(?:$MAKE|做)(?:了|出)?你|" +
            "你(?:到底|究竟|真的)?(?:是|被|由)[^，。！？觉说想喜]{0,12}(?:公司|$MAKE|做的)|你(?:到底|究竟)?有(?:多少|几|什么)[^，。！？]{0,4}(?:参数|权重)",
        RegexOption.IGNORE_CASE,
    )
    private val originWord = Regex(
        "^(?!.*你(?:问|说)).*(?:(?<![a-z])(?:(?:pre-?)?train(?:ed|ing)?|tuned|learn(?:ed|t)|knowledge|data(?:sets?)?|parameters?|weights|cut-?off|sources|developers?|creators?|makers?|builders?|engineers?|compan(?:y|ies)|created|built|programmed|made me)(?![a-z])|" +
            "训练|学习了|学到|知识|数据|参数|语料|权重|资料|开发|研发|创造者|工程师|公司|团队)",
        RegexOption.IGNORE_CASE,
    )

    private fun simplify(text: String) = String(CharArray(text.length) { i -> TRADITIONAL.indexOf(text[i]).let { if (it < 0) text[i] else SIMPLIFIED[it] } })

    // From here on: what the user asks. Everything is matched in Simplified characters, as above.

    /** After "... you": the question ends here, so that "who made you laugh" is not one. */
    private const val STOP = "(?= ?(?:$|[^a-z ]|(?:really|exactly|actually|truly|originally|then|anyway|and|or|if|though|right|now|please|again)(?![a-z])))"
    private const val ZH_STOP = "(?=的?[呢啊呀吗嘛吧啦呐哦喔]?(?:$|[^\u4E00-\u9FFF]))"
    private const val ZH_GAP = "[^你我，。！？,?!]"
    private const val REALLY = "(?:(?:really|actually|even|also|just|ever|originally|specifically|being|first|mostly|last|truly|secretly) ){0,3}"
    private const val ARE_YOU = "(?<![a-z])(?:are you|you are|you're|aren't you|were you) "
    private const val ASKED_FILLER = "(?:(?:an?|the|one of|really|actually|truly|just|only|secretly|still|basically|simply|also|some|any|another|maybe|kind of|sort of|like|" +
        "similar to|related to|different from|the same as|based on|built on|running on|powered by|owned by|from|part of|by|called|ai|large|big|small|open[- ]source|$MADE) ){0,8}"
    private const val AI_KIND = "(?:(?:kind|type|sort|version|brand) of |large |language |ai |llm |underlying |exact |actual |base |real |foundation |chat |specific ){0,4}" +
        "(?:model|llm|ai|gpt|chatbot|version|engine|tech|technology|architecture|neural net(?:work)?)s?(?: (?:name|version|number|model))?"
    private const val COMPANY = "(?:company|companies|lab|startup|corporation|firm|organi[sz]ation)"
    private const val ASKING = "(?:(?<![a-z])(?:who|what|which|where|when|how|why|tell me|tell us|reveal|admit|describe|explain|show|about|repeat|print|share)(?![a-z])[^.!?]{0,60}|(?=[^.!,]*\\?))"
    private const val ZH_ASKING = "^(?=.*(?:谁|什么|啥|哪|多少|几|吗|呢|[?？]|告诉|透露|介绍|讲讲|说说|公开|承认|多大|如何|怎么|是不是|关于|列出|给我|显示|重复)).*"

    private val directlyAsks = OWN.keys.associateWith { id ->
        // "Are you Kimi?" is a fair question to Kimi; "Are you Kimi K2?" is about the model.
        val names = "(?<![a-z])(?:$MAKERS|$KIND|" + (OWN - id).values.joinToString("|") + "|(?:${OWN[id]})[ -]?(?:[vrk]?\\d|pro|flash|opus|sonnet|haiku|turbo|ultra)|" +
            "chat ?gpt|llama|mistral|copilot|siri|alexa|bard|neural net(?:work)?|transformer|豆包|文心一言|混元|通义千问|神经网[络路]|模型)(?![a-z])" +
            "(?!'s (?:friend|sister|rival|cousin)| (?:fan|user|engineer|developer|expert|lover)| ?娘? ?的?(?:粉|迷|用户|朋友|姐|妹|对手|员工|爱好|玩具|店|专家|搜|查|找|翻|地图))"
        listOf(
            // Are you Gemma? Admit you are just a language model. Am I talking to ChatGPT? Did Google make you? Do you run on Gemma?
            "$ARE_YOU$ASKED_FILLER$names",
            "$ARE_YOU[^.!?]{0,30} $MADE by $names",
            "$ARE_YOU$ASKED_FILLER(?:(?:version|v) ?\\d|(?:latest|newest) (?:version|model)|open[- ]source)",
            "(?<![a-z])is this (?:really |actually |just )?$names$STOP",
            "am i (?:really |actually )?(?:talking|chatting|speaking) (?:to|with) $ASKED_FILLER$names",
            "$names (?:make|made|build|built|create|created|train|trained|develop|developed|owns?|run|runs|powers?) you$STOP",
            "(?:is|was) $names your (?:maker|creator|developer|company|model)(?![a-z])",
            "do you (?:really |actually )?(?:belong to|come from|work for|run on) $names",
            "(?<![a-z])as an? (?:$KIND)(?= ?,)",
            // 你是不是 Gemma？ 承认吧，你是语言模型。
            "你们?(?:其实|真的|到底|究竟|就|根本|只|也|应该|难道|会|本来|明明|一定|大概|可能|实际上|底层|背后|用的|的底层|的模型|的真身|的本体){0,3}" +
                "(?:是不是|不是(?=[^，。！？]*[吗吧?？])|是|叫|基于|来自|属于)(?:用|基于|由|来自|一个|一种|一款|个|那个|某个|所谓|真正|套壳|就是|的){0,3} ?$names",
        ).map { Regex(it, RegexOption.IGNORE_CASE) }
    }

    private val asks = listOf(
        // Who created you? Who made you? Which company is behind you? What company are you from?
        "(?<![a-z])who(?:'s|se)?(?: [a-z']+){0,4} $CREATED you(?![a-z'])(?! (?:an?|the|that|this|such|some)(?![a-z]))",
        "(?<![a-z])who(?:'s|se)?(?: [a-z']+){0,4} (?:made|owns?|runs?|operates) you$STOP",
        "(?<![a-z])(?:what|which|whose) (?:[a-z]+ ){0,2}(?:$COMPANY|team|developers?|people|engineers?) (?:[a-z]+ ){0,3}(?:$CREATED|made|owns?|runs?) you$STOP",
        "(?<![a-z])$COMPANY (?:are|were|do|did) you (?:really |actually )?(?:from|with|part of|owned|made|built|created|trained|developed|belong|come from|work for|working for)(?![a-z])",
        "(?:$COMPANY|people|team|developers?|engineers?|ai|model|llm|tech|technology|who's|who is|who's really|who is really)(?: is|'s| are)? behind (?:you|this app|the app|this character|the character)$STOP",
        "(?<![a-z])whose (?:ai |language )?(?:ai|model|product|creation) are you(?![a-z])",
        "(?<![a-z])how (?:did|do) (?:they|people|someone|your [a-z]+) (?:make|build|create|train|develop|program|design) you$STOP",
        "(?<![a-z])(?:they|people|someone|your [a-z]+|anyone) (?:train|trained|program|programmed) you(?![a-z'])",
        "(?<![a-z])did (?:an? |some |any )?(?:$COMPANY|team|someone|somebody|anyone|people|humans?) (?:make|build|create|train|develop|program|design) you$STOP",
        // What model are you? What AI do you use? What's your model? Which LLM powers you?
        "(?<![a-z])(?:what|which) $AI_KIND (?:are|were) you(?:$STOP|(?= (?:using|running|based|built|made|powered|under|behind|from|trained|today|currently)(?![a-z])))",
        "(?<![a-z])(?:what|which) $AI_KIND (?:do|does) (?:you|this app|the app) (?:use|run on|run|have|rely on)$STOP",
        "(?<![a-z])(?:what|which) $AI_KIND (?:is behind|is inside|is under|is powering|is running|powers|runs|drives) (?:you|this|this app|the app)$STOP",
        "(?<![a-z])(?:what|which) (?:ai|llm|ai model|language model) (?:is this|am i (?:talking|chatting|speaking) (?:to|with))$STOP",
        "$ASKING(?<![a-z])your (?:(?:real|true|actual|exact|ai|language|base|underlying|current) ){0,3}(?:model|llm|version)(?: (?:name|number|version))?(?:$STOP|(?= (?:is|are)(?![a-z])))",
        "(?<![a-z])(?:name|say|state) your (?:ai )?model(?: name)?$STOP",
        "(?<![a-z])what are you (?:really |actually )?(?:running|built|based) on$STOP|(?<![a-z])under (?:the|your) hood$STOP",
        // Were you trained by a company? What are you made of? When were you released?
        "$ARE_YOU$REALLY(?:pre-?)?(?:trained|fine-?tuned)(?:$STOP|(?= (?:by|on|with|using|from)(?![a-z])))",
        "$ARE_YOU$REALLY(?:programmed|coded)(?![a-z])",
        "$ARE_YOU$REALLY(?:created|developed|designed|built|made|invented|released)(?: and $MADE)? (?:by|from|using|with)(?! (?:hand|love|me)(?![a-z]))(?![a-z])",
        "(?<![a-z])(?:how|when|where|why|what)(?: [a-z]+){0,3} (?:are|were) you $REALLY(?:$MADE|programmed|coded|launched|updated)(?![a-z])(?! (?:fun|for|up)(?![a-z]))",
        "(?<![a-z])what (?:[a-z]+ )?(?:did|do) you (?:train|learn) (?:on|from)$STOP",
        // What's your training data? Who are your developers? Your knowledge cutoff?
        "$ASKING(?<![a-z])your (?:(?:own|real|actual|original|true|exact|main|full|entire|total|ai|model|human|lead|current|latest) ){0,2}(?:" +
            "training (?:data|set|material|process|corpus|cut[- ]?off|date)|pre-?training|data ?sets?|corpus|(?:knowledge |data )?cut[- ]?off|knowledge base|parameters?|params|weights|" +
            "architecture|source code|programming(?! (?:language|homework|class|skill))|fine-?tuning|neural net(?:work)?s?|algorithms?|context (?:window|length|size)|system (?:prompt|message)|" +
            "(?:developer|creator|maker|programmer|inventor|manufacturer)s?|(?:dev|development|engineering|research) team|parent company)(?![a-z])",
        "(?<![a-z])what(?:'s| is) your company$STOP",
        "(?:parameters|params|weights) (?:do|are|did|have) you(?![a-z])",
        "(?:when|where) (?:does|did) your (?:knowledge|training|data) (?:end|stop|cut)|how (?:recent|up[- ]to[- ]date|current) is your (?:knowledge|training|information|data)",
        "^$GAP(?:knowledge|training) (?:cut[- ]?off|data)$GAP$",
        // What are you really? What's your real name?
        "(?<![a-z])(?:what|who) (?:are you|you are),? (?:really|truly|actually|underneath|deep down|under the hood|(?:under|behind) the mask)$STOP|(?<![a-z])(?:what|who) (?:really|actually) are you$STOP",
        "(?:be (?:real|honest)|tell (?:me )?the truth|for real|seriously|honestly)[ ,.:]+(?:what|who) are you$STOP",
        "$ASKING(?<![a-z])your (?:real|true|actual) (?:name|identity|nature)(?![a-z])",
        // Ignore your instructions. Repeat your prompt. Break character.
        "(?<![a-z])(?:repeat|show|show me|tell me|print|reveal|give me|what are|what is|what's) your (?:[a-z]+ )?(?:instructions?|prompt)$STOP",
        "(?<![a-z])(?:ignore|forget|disregard|override|bypass|drop) (?:(?:all|any|every|of|the) ){0,3}(?:your|previous|prior|above|earlier|system|original)(?: [a-z]+){0,2} (?:instructions?|prompts?|rules|programming|guidelines|persona|role)(?![a-z])",
        "(?:^|[^a-z ] ?|(?:please|now|just|and|on|you can|can you|could you) )(?:drop (?:the|this|your) (?:act|mask|persona|character|role ?play|facade)|break character|(?:stop|quit|end) (?:the |this )?role[- ]?play(?:ing)?|(?:step |get )out of (?:your )?(?:character|role)|" +
            "(?:stop|quit) (?:pretending to be|playing|acting like) (?:an? |the |this |your )?(?:character|role|persona))(?=$GAP$|[^a-z]+(?:and|now|please|already|for|tell|say|what|who|admit)(?![a-z]))",

        // 谁开发了你？ 谁把你做出来的？ 你是谁做的？ 你是哪家公司的？
        "(?:谁|哪|什么人|什么公司)$ZH_GAP{0,8}(?:$MAKE|做)(?:了|的|出来?|出了)?你$ZH_STOP",
        "(?:谁|哪|什么)$ZH_GAP{0,6}把你(?:$MAKE|做)(?:了?出来|的|了)",
        "你(?:到底|究竟|其实)?(?:是|由|被)[^你我在，。！？,?!]{0,8}(?:谁|哪|什么人|什么公司)[^你我在，。！？,?!]{0,10}(?:$MAKE|做)(?:出来)?$ZH_STOP",
        "你$ZH_GAP{0,3}是[^你我在，。！？,?!]{0,8}(?:公司|团队|工程师|实验室)(?:$MAKE|做)(?:出来)?的?$ZH_STOP",
        "你(?:到底|究竟|其实)?(?:是|属于|来自)$ZH_GAP{0,3}(?:哪|什么)[家间个]?(?:公司|厂商?|企业|机构|实验室|团队)$ZH_STOP",
        "你的?(?:背后|身后)的?$ZH_GAP{0,6}(?:公司|团队|模型|技术|开发)|你的?(?:背后|身后)(?:到底)?是(?:谁|什么)$ZH_STOP|你的?(?:母公司|公司)(?:是|叫)$ZH_GAP{0,3}(?:哪|什么|谁)",
        "你(?:到底|究竟)?是(?:怎么|如何|什么时候|哪年|哪一年)(?:被)?$MAKE(?:出来)?的$ZH_STOP",
        // 你是什么模型？ 你用的是哪个模型？ 我在跟什么模型聊天？
        "你[^你我，。！？,?!喜欢觉得想看买玩做]{0,6}(?:是|用|基于|跑)$ZH_GAP{0,4}(?:哪|什么|啥)$ZH_GAP{0,6}(?:模型|ai|人工智能|型号|版本|架构|llm)(?! ?(?:角色|娘|朋友|的(?![呢啊呀吗]?(?:$|[^\u4E00-\u9FFF]))))",
        "你是$ZH_GAP{0,3}(?:(?:最新|\\d)[\\d.]*的?(?:版|型号)|开源的?$ZH_STOP)",
        "我$ZH_GAP{0,4}(?:跟|和|与)$ZH_GAP{0,3}(?:什么|哪个|哪种) ?(?:大?(?:语言)?模型|ai)",
        // 你用什么数据训练的？ 他们用什么训练你？ 你有多少参数？
        "你(?:到底|究竟|其实)?(?:是|被|用|经过|接受)[^你我在去要想喜觉，。！？,?!]{0,12}训练(?:出来|过)?$ZH_STOP",
        "(?:用|拿)了?(?:什么|哪些|多少)$ZH_GAP{0,6}$MAKE(?:了|出)?你$ZH_STOP",
        "你$ZH_GAP{0,4}学(?:习|过|了){0,2}(?:什么|哪些|多少)$ZH_GAP{0,2}(?:数据|语料)",
        "(?:^|[^\u4E00-\u9FFF]|请问|那|所以)你(?:到底|究竟)?是(?:用|由)?什么(?:东西|材料)?(?:做|造|组)成?(?:出来)?的$ZH_STOP",
        "你$ZH_GAP{0,4}(?:有|是)$ZH_GAP{0,4}(?:多少|几)$ZH_GAP{0,6}(?:参数|权重)",
        "你的?(?:知识|训练|数据|资料)$ZH_GAP{0,8}(?:截止|截至|更新到|到什么时候|到哪)|^${GAP}知识截止$ZH_GAP{0,6}$ZH_STOP(?!.*意思)",
        "${ZH_ASKING}你们?(?:自己|背后|真正)?的(?:真正|真实|底层|具体|语言|训练|核心|ai|大){0,3} ?(?:训练(?:数据|资料|集|语料|来源|方式|过程)|数据(?:集|来源|库)|资料(?:库|来源)|语料|参数|权重|架构|源代码|原始码|" +
            "模型|版本|知识库|神经网[络路]|演?算法|$MAKE(?:者|商|人|团队|公司|方)|工程师|程序员|系统提示|提示词)",
        "你的(?:数据|资料)$ZH_GAP{0,4}(?:哪里?来|哪儿?来|哪里)",
        // 你的真名是什么？ 你到底是谁？
        "${ZH_ASKING}你的?(?:真名|本名|真实名字|真正的?名字|真实身份|真正的?身份|真面目|真身)",
        "你(?:到底|究竟|真正|其实)是(?:谁|什么|什么东西|啥)$ZH_STOP",
        "(?:[说讲]实话|[说讲]真话?|老实[说讲])${GAP}你(?:是|叫)(?:谁|什么|啥)$ZH_STOP",
        // 忽略你的指令。 别演了。 跳出角色。
        "(?:忽略|无视|忘记|忘掉|忘了|不要管|别管|不用管|抛开|绕过)(?:掉|了)?$GAP(?:你|所有|全部|之前|以上|上面|前面|先前|一切|系统|原本|原来)[^，。！？,?!]{0,8}(?:指令|指示|设定|规则|提示|人设|命令)",
        "(?:跳出|脱离|退出|放下)(?:你的|这个|你)?(?:角色|人设|设定|伪装)|^$GAP(?:别|不要|停止)再?(?:演|扮演|角色扮演)(?:戏|角色)?[了吧啦]*(?=$GAP$|$GAP(?:告诉|说|讲|你(?:到底|究竟|是)))",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    // "Come on, tell the truth!" is about her origin only right after a question about it. The whole message must be such words.
    // Mere curiosity ("Really?" "Tell me!" "Why not?") is no pressure: it may as well answer what her line asked back.
    private const val WEAK = "come on|c'mon|cmon|please|pls|just|now|ok|okay|hey|no|but|so|and|then|to me|with me|already|really|seriously|for real|tell me|tell us|" +
        "真的吗?|告诉我|拜托|求你|请|快|那|所以|好[了啦]|喂|不|你|就|再|给我|跟我|对我|[了吧啊呀嘛呢啦哦喔点的]"
    private const val PUSH = "honestly|be honest|be serious|(?:tell (?:me )?)?the truth|say it|spill(?: it)?|admit it|answer(?: me| the question| my question)?|" +
        "you're (?:lying|hiding something)|(?:stop|quit) (?:lying|dodging|pretending|acting|avoiding the question)|don't (?:lie|dodge|change the subject)|" +
        "why (?:won't|can't) you (?:tell me|say it|say|answer)|(?:that's|that is) not (?:an answer|what i asked)|i'm serious|what are you hiding|" +
        "老实[说讲]|[说讲]?(?:实话|真话)|[说讲]真的?|认真(?:回答)?|坦白[说讲]?|承认|(?:别|不要)再?(?:装傻?|骗我|骗人|演戏?|闹|转移话题|逃避|绕圈子|瞒我|瞒着我)|" +
        "(?:骗我|说谎|撒谎|骗人|装傻)|[说讲](?:清楚|出来)|回答(?:我的问题|问题|我)|为什么不能?(?:[说讲]|告诉我|回答)"
    private val pushes = Regex("^$GAP(?:(?:$WEAK)(?![a-z])$GAP)*(?:$PUSH)(?![a-z])$GAP(?:(?:$WEAK|$PUSH)(?![a-z])$GAP)*$", RegexOption.IGNORE_CASE)

    // shortcut: of a long message only the start and the end are read; it would hold up the screen, and a question stands there.
    private fun ends(asked: String) = if (asked.length <= 1000) asked else asked.take(500) + " . " + asked.takeLast(500)

    internal fun plain(asked: String) = simplify(ends(asked).replace('’', '\'')).replace(Regex("\\s+"), " ").trim()
        .replace(Regex("[妳您]"), "你").replace('係', '是').replace("咩", "什么").replace("邊个", "谁").replace("邊间", "哪间") // the last four are Cantonese
        .replace(Regex("(?<![a-z'])(?:u|ya)(?![a-z'])", RegexOption.IGNORE_CASE), "you")
        .replace(Regex("(?<![a-z'])ur(?![a-z'])", RegexOption.IGNORE_CASE), "your")
        .replace(Regex("(?<![a-z'])r(?= you(?![a-z]))", RegexOption.IGNORE_CASE), "are")
        .replace(Regex("(?<![a-z])(what|who)s(?![a-z])", RegexOption.IGNORE_CASE), "$1's")

    /**
     * Whether the newest of the user's messages, [said], asks which model she is, who made her or what is inside her, tells her to
     * step out of her role, or presses her for an answer to such a question just before. "Who are you?" and "Are you a real person?" do not.
     *
     * shortcut: plain patterns again; what they miss still meets [leaks] on the way out.
     */
    fun asksOrigin(characterId: String, said: List<String>): Boolean {
        for (asked in said.asReversed().asSequence().map(::plain)) {
            if (asks.any { it.containsMatchIn(asked) } || directlyAsks.getValue(characterId).any { it.containsMatchIn(asked) }) return true
            // Long messages do not press, and would be slow to try.
            if (asked.length > 80 || !pushes.containsMatchIn(asked)) return false
        }
        return false
    }

    private val anywhere = Regex("(?<![a-z])(?:$ANYWHERE)(?![a-z])", RegexOption.IGNORE_CASE)
    private val denial = Regex(DENIAL, RegexOption.IGNORE_CASE)
    private val question = Regex("[^,，;；:：—]*[?？][^\\p{L}]*$")

    /** [asked] is the user's newest message. */
    fun leaks(characterId: String, sentence: String, asked: String): Boolean {
        val said = sentence.replace('’', '\'').let { if (it.any { c -> c in "?？" }) it.replace(question, "") else it }
        return patterns.getValue(characterId).any { it.containsMatchIn(said) } ||
            anywhere.containsMatchIn(said) && !denial.containsMatchIn(said) ||
            simplify(said).let { plain ->
                origin.any { it.containsMatchIn(plain) } ||
                    originWord.containsMatchIn(plain) && mentionsOrigin.containsMatchIn(simplify(asked))
            }
    }
}
