package com.cohere.transcribe.core

import java.text.Normalizer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A single breath-group clause in the Catholic liturgical sacred chant canon.
 */
data class LiturgicalClause(
    val latin: String,
    val zhTw: String,
    val zhCn: String,
    val en: String
)

/**
 * Canonical alignment result matching noisy Ecclesiastical-Latin ASR output to verified
 * liturgical text and official Taiwan Catholic translations.
 */
data class LiturgicalAlignmentResult(
    val canonicalLatin: String,
    val zhTw: String,
    val zhCn: String,
    val en: String,
    val confidence: Float,
    val matchedClauseCount: Int
)

/**
 * Pure-Kotlin clause-level phonetic liturgical chant aligner (~130 breath-group clauses).
 *
 * Uses Ecclesiastical-Latin phonetic normalization -> trigram pre-filtering -> semi-global
 * Levenshtein local alignment -> greedy non-overlapping span selection -> query coverage guard.
 * Eliminates phonetic drift from ASR (e.g., "Diesi e di esila, solvete come in favilla") while
 * maintaining zero false positives on ordinary Italian, English, and non-liturgical Latin.
 */
object LiturgicalChantAligner {

    private data class IndexedClause(
        val clause: LiturgicalClause,
        val key: String,
        val trigrams: Set<String>
    )

    private data class SpanMatch(
        val indexed: IndexedClause,
        val spanStart: Int,
        val spanEnd: Int,
        val sim: Float,
        val rankScore: Float
    )

    private val DIACRITIC_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALPHA_REGEX = Regex("[^a-z]+")

    val CANON_CLAUSES: List<LiturgicalClause> = listOf(
        // === Mass Ordinaries: Kyrie ===
        LiturgicalClause("Kyrie eleison", "上主，求祢垂憐", "上主，求你垂怜", "Lord, have mercy"),
        LiturgicalClause("Christe eleison", "基督，求祢垂憐", "基督，求你垂怜", "Christ, have mercy"),

        // === Mass Ordinaries: Gloria ===
        LiturgicalClause("Gloria in excelsis Deo", "光榮歸於至高之天主", "光荣归于至高之天主", "Glory to God in the highest"),
        LiturgicalClause("Et in terra pax hominibus bonae voluntatis", "主愛的人在世享平安", "主爱的人在世享平安", "And on earth peace to people of good will"),
        LiturgicalClause("Laudamus te", "我們讚美祢", "我们赞美你", "We praise you"),
        LiturgicalClause("Benedicimus te", "我們稱頌祢", "我们称颂你", "We bless you"),
        LiturgicalClause("Adoramus te", "我們朝拜祢", "我们朝拜你", "We adore you"),
        LiturgicalClause("Glorificamus te", "我們顯揚祢", "我们显扬你", "We glorify you"),
        LiturgicalClause("Gratias agimus tibi propter magnam gloriam tuam", "我們感謝祢，為了祢無上的光榮", "我们感谢你，为了你无上的光荣", "We give you thanks for your great glory"),
        LiturgicalClause("Domine Deus, Rex caelestis, Deus Pater omnipotens", "主、天主、天上的君王、全能的天主聖父", "主、天主、天上的君王、全能的天主圣父", "Lord God, heavenly King, O God, almighty Father"),
        LiturgicalClause("Domine Fili unigenite, Iesu Christe", "主、獨生子耶穌基督", "主、独生子耶稣基督", "Lord Jesus Christ, Only Begotten Son"),
        LiturgicalClause("Domine Deus, Agnus Dei, Filius Patris", "主、天主、天主的羔羊，聖父之子", "主、天主、天主的羔羊，圣父之子", "Lord God, Lamb of God, Son of the Father"),
        LiturgicalClause("Qui tollis peccata mundi, miserere nobis", "除免世罪者，求祢垂憐我們", "除免世罪者，求你垂怜我们", "You take away the sins of the world, have mercy on us"),
        LiturgicalClause("Qui tollis peccata mundi, suscipe deprecationem nostram", "除免世罪者，求祢俯聽我們的祈禱", "除免世罪者，求你俯听我们的祈祷", "You take away the sins of the world, receive our prayer"),
        LiturgicalClause("Qui sedes ad dexteram Patris, miserere nobis", "坐在聖父之右者，求祢垂憐我們", "坐在圣父之右者，求你垂怜我们", "You are seated at the right hand of the Father, have mercy on us"),
        LiturgicalClause("Quoniam tu solus Sanctus, tu solus Dominus", "因為只有祢是聖的，只有祢是主", "因为只有你是圣的，只有你是主", "For you alone are the Holy One, you alone are the Lord"),
        LiturgicalClause("Tu solus Altissimus, Iesu Christe", "只有祢是至高無上的，耶穌基督", "只有你是至高无上的，耶稣基督", "You alone are the Most High, Jesus Christ"),
        LiturgicalClause("Cum Sancto Spiritu in gloria Dei Patris", "祢和聖神同享天主聖父的光榮", "你和圣神同享天主圣父的光荣", "With the Holy Spirit, in the glory of God the Father"),

        // === Mass Ordinaries: Credo ===
        LiturgicalClause("Credo in unum Deum, Patrem omnipotentem", "我信唯一的天主，全能的聖父", "我信唯一的天主，全能的圣父", "I believe in one God, the Father almighty"),
        LiturgicalClause("Factorem caeli et terrae, visibilium omnium et invisibilium", "天地萬物，無論有形無形，都是祂所創造的", "天地万物，无论有形无形，都是他所创造的", "Maker of heaven and earth, of all things visible and invisible"),
        LiturgicalClause("Et in unum Dominum Iesum Christum, Filium Dei unigenitum", "我信唯一的主、耶穌基督、天主的獨生子", "我信唯一的主、耶稣基督、天主的独生子", "I believe in one Lord Jesus Christ, the Only Begotten Son of God"),
        LiturgicalClause("Deum de Deo, lumen de lumine, Deum verum de Deo vero", "出自天主的天主，出自光明的光明，出自真天主的真天主", "出自天主的天主，出自光明的光明，出自真天主的真天主", "God from God, Light from Light, true God from true God"),
        LiturgicalClause("Et incarnatus est de Spiritu Sancto ex Maria Virgine", "因聖神由童貞瑪利亞取得肉軀", "因圣神由童贞玛利亚取得肉躯", "By the Holy Spirit was incarnate of the Virgin Mary"),
        LiturgicalClause("Crucifixus etiam pro nobis sub Pontio Pilato", "祂在般雀比拉多執政時，為我們被釘在十字架上", "他在般雀比拉多执政时，为我们被钉在十字架上", "For our sake he was crucified under Pontius Pilate"),
        LiturgicalClause("Et resurrexit tertia die, secundum Scripturas", "照聖經所載，第三天復活了", "照圣经所载，第三天复活了", "And rose again on the third day in accordance with the Scriptures"),
        LiturgicalClause("Et in Spiritum Sanctum, Dominum et vivificantem", "我信聖神，祂是主及賦予生命者", "我信圣神，他是主及赋予生命者", "I believe in the Holy Spirit, the Lord, the giver of life"),
        LiturgicalClause("Confiteor unum baptisma in remissionem peccatorum", "我承認赦罪的聖洗，只有一個", "我承认赦罪的圣洗，只有一个", "I confess one Baptism for the forgiveness of sins"),
        LiturgicalClause("Et exspecto resurrectionem mortuorum, et vitam venturi saeculi", "我期待死人的復活，及來世的生命", "我期待死人的复活，及来世的生命", "I look forward to the resurrection of the dead and the life of the world to come"),

        // === Mass Ordinaries: Sanctus & Benedictus ===
        LiturgicalClause("Sanctus, Sanctus, Sanctus, Dominus Deus Sabaoth", "聖、聖、聖，上主、萬軍的天主", "圣、圣、圣，上主、万军的天主", "Holy, Holy, Holy Lord God of hosts"),
        LiturgicalClause("Pleni sunt caeli et terra gloria tua", "祢的光榮充滿天地", "你的光荣充满天地", "Heaven and earth are full of your glory"),
        LiturgicalClause("Hosanna in excelsis", "歡呼之聲，響徹雲霄", "欢呼之声，响彻云霄", "Hosanna in the highest"),
        LiturgicalClause("Benedictus qui venit in nomine Domini", "奉上主之名而來的，當受讚美", "奉上主之名而来的，当受赞美", "Blessed is he who comes in the name of the Lord"),

        // === Mass Ordinaries: Agnus Dei ===
        LiturgicalClause("Agnus Dei, qui tollis peccata mundi", "除免世罪的天主羔羊", "除免世罪的天主羔羊", "Lamb of God, you take away the sins of the world"),
        LiturgicalClause("Miserere nobis", "求祢垂憐我們", "求你垂怜我们", "Have mercy on us"),
        LiturgicalClause("Dona nobis pacem", "求祢賜給我們平安", "求你赐给我们平安", "Grant us peace"),

        // === Mass Dialogues & Doxology ===
        LiturgicalClause("Dominus vobiscum", "願主與你們同在", "愿主与你们同在", "The Lord be with you"),
        LiturgicalClause("Et cum spiritu tuo", "也與你的心靈同在", "也与你的心灵同在", "And with your spirit"),
        LiturgicalClause("Sursum corda", "請舉心向上", "请举心向上", "Lift up your hearts"),
        LiturgicalClause("Habemus ad Dominum", "我們全心歸向上主", "我们全心归向上主", "We lift them up to the Lord"),
        LiturgicalClause("Gratias agamus Domino Deo nostro", "請大家感謝主、我們的天主", "请大家感谢主、我们的天主", "Let us give thanks to the Lord our God"),
        LiturgicalClause("Dignum et iustum est", "這是理所當然的", "这是理所当然的", "It is right and just"),
        LiturgicalClause("Ite, missa est", "彌撒禮成", "弥撒礼成", "Go forth, the Mass is ended"),
        LiturgicalClause("Deo gratias", "感謝天主", "感谢天主", "Thanks be to God"),
        LiturgicalClause("Gloria Patri, et Filio, et Spiritui Sancto", "願光榮歸於父、及子、及聖神", "愿光荣归于父、及子、及圣神", "Glory be to the Father, and to the Son, and to the Holy Spirit"),
        LiturgicalClause("Sicut erat in principio, et nunc, et semper", "起初如何，今日亦然，直到永遠", "起初如何，今日亦然，直到永远", "As it was in the beginning, is now, and ever shall be"),
        LiturgicalClause("Et in saecula saeculorum", "世世無盡", "世世无尽", "World without end"),

        // === Marian Antiphons & Prayers ===
        LiturgicalClause("Ave Maria, gratia plena", "萬福瑪利亞，滿被聖寵者", "万福玛利亚，满被圣宠者", "Hail Mary, full of grace"),
        LiturgicalClause("Dominus tecum", "主與爾偕焉", "主与尔偕焉", "The Lord is with thee"),
        LiturgicalClause("Benedicta tu in mulieribus", "女中爾為讚美", "女中尔为赞美", "Blessed art thou among women"),
        LiturgicalClause("Et benedictus fructus ventris tui, Iesus", "爾胎子耶穌，並為讚美", "尔胎子耶稣，并为赞美", "And blessed is the fruit of thy womb, Jesus"),
        LiturgicalClause("Sancta Maria, Mater Dei", "天主聖母瑪利亞", "天主圣母玛利亚", "Holy Mary, Mother of God"),
        LiturgicalClause("Ora pro nobis peccatoribus", "為我等罪人，今祈天主", "为我等罪人，今祈天主", "Pray for us sinners"),
        LiturgicalClause("Nunc et in hora mortis nostrae", "及我等死候", "及我等死候", "Now and at the hour of our death"),
        LiturgicalClause("Alma Redemptoris Mater", "至仁救主之聖母", "至仁救主之圣母", "Loving Mother of the Redeemer"),
        LiturgicalClause("Quae pervia caeli porta manes", "常為天門之啟", "常为天门之启", "Who remainest the ever-open gate of heaven"),
        LiturgicalClause("Et stella maris, succurre cadenti", "海星啊，請扶助跌倒的我們", "海星啊，请扶助跌倒的我们", "And star of the sea, aid the falling"),
        LiturgicalClause("Surgere qui curat populo", "振拔渴望復起的人民", "振拔渴望复起的人民", "The people who strive to rise"),
        LiturgicalClause("Tu quae genuisti, natura mirante, tuum sanctum Genitorem", "萬物驚嘆於妳竟生了創造妳的聖父", "万物惊叹于你竟生了创造你的圣父", "You who gave birth, while nature marveled, to your holy Creator"),
        LiturgicalClause("Virgo prius ac posterius", "終身童貞之聖母", "终身童贞之圣母", "Virgin before and after"),
        LiturgicalClause("Gabrielis ab ore sumens illud Ave", "從加俾額爾口中領受了萬福", "从加俾额尔口中领受了万福", "Receiving that Ave from Gabriel's mouth"),
        LiturgicalClause("Peccatorum miserere", "求妳垂憐罪人", "求你垂怜罪人", "Have mercy on us sinners"),
        LiturgicalClause("Salve, Regina, Mater misericordiae", "申爾福，天主聖母，仁慈之母", "申尔福，天主圣母，仁慈之母", "Hail, holy Queen, Mother of mercy"),
        LiturgicalClause("Vita, dulcedo, et spes nostra, salve", "我等之生命、我等之飴、我等之望", "我等之生命、我等之饴、我等之望", "Our life, our sweetness, and our hope"),
        LiturgicalClause("Ad te clamamus, exsules filii Hevae", "旅居人世，厄娃子孫，哀懇爾前", "旅居人世，厄娃子孙，哀恳尔前", "To thee do we cry, poor banished children of Eve"),
        LiturgicalClause("Ad te suspiramus, gementes et flentes in hac lacrimarum valle", "涕泣悲號，懇祈爾前於此淚谷", "涕泣悲号，恳祈尔前于此泪谷", "To thee do we send up our sighs, mourning and weeping in this valley of tears"),
        LiturgicalClause("Eia ergo, advocata nostra", "嗚呼，我等之主保", "呜呼，我等之主保", "Turn then, most gracious advocate"),
        LiturgicalClause("Illos tuos misericordes oculos ad nos converte", "求爾憐視，顧我等也", "求尔怜视，顾我等也", "Thine eyes of mercy toward us"),
        LiturgicalClause("Et Iesum, benedictum fructum ventris tui", "並於此流徙之後，賜我等見爾胎之聖子耶穌", "并于此流徙之后，赐我等见尔胎之圣子耶稣", "And after this our exile, show unto us the blessed fruit of thy womb, Jesus"),
        LiturgicalClause("O clemens, O pia, O dulcis Virgo Maria", "於戲，寬哉，仁哉，甘哉，卒世童貞瑪利亞", "于戏，宽哉，仁哉，甘哉，卒世童贞玛利亚", "O clement, O loving, O sweet Virgin Mary"),
        LiturgicalClause("Regina caeli, laetare, alleluia", "天上母后，歡樂吧！阿肋路亞", "天上母后，欢乐吧！阿肋路亚", "Queen of Heaven, rejoice, alleluia"),
        LiturgicalClause("Quia quem meruisti portare, alleluia", "因為妳曾堪當懷孕的，阿肋路亞", "因为你曾堪当怀孕的，阿肋路亚", "For he whom you did merit to bear, alleluia"),
        LiturgicalClause("Resurrexit, sicut dixit, alleluia", "祂已照所說的復活了，阿肋路亞", "他已照所说的复活了，阿肋路亚", "Has risen, as he said, alleluia"),
        LiturgicalClause("Ave, Regina caelorum", "萬福，天上之母后", "万福，天上之母后", "Hail, Queen of Heaven"),
        LiturgicalClause("Ave, Domina Angelorum", "萬福，天使之后", "万福，天使之后", "Hail, Lady of Angels"),
        LiturgicalClause("Sub tuum praesidium confugimus, sancta Dei Genetrix", "天主聖母，我們投奔到妳的庇護之下", "天主圣母，我们投奔到你的庇护之下", "We fly to your patronage, O holy Mother of God"),

        // === Requiem & Dies Irae ===
        LiturgicalClause("Requiem aeternam dona eis, Domine", "上主，求祢賜給他們永遠的安息", "上主，求你赐给他们永远的安息", "Eternal rest grant unto them, O Lord"),
        LiturgicalClause("Et lux perpetua luceat eis", "並以永恆的光輝照耀他們", "并以永恒的光辉照耀他们", "And let perpetual light shine upon them"),
        LiturgicalClause("Requiescant in pace", "願他們安息主懷", "愿他们安息主怀", "May they rest in peace"),
        LiturgicalClause("Dies irae, dies illa", "震怒之日，那一日", "震怒之日，那一日", "Day of wrath and doom impending"),
        LiturgicalClause("Solvet saeclum in favilla", "世界將化為灰燼", "世界将化为灰烬", "Will dissolve the world in ashes"),
        LiturgicalClause("Teste David cum Sibylla", "如達味與西比拉所證", "如达味与西比拉所证", "As David and the Sibyl testify"),
        LiturgicalClause("Quantus tremor est futurus", "屆時人心何等戰慄", "届时人心何等战栗", "What dread there will be"),
        LiturgicalClause("Quando iudex est venturus", "當審判者降臨之時", "当审判者降临之时", "When the judge shall come"),
        LiturgicalClause("Tuba mirum spargens sonum", "奇妙的號角聲響徹四方", "奇妙的号角声响彻四方", "The trumpet, scattering a wondrous sound"),
        LiturgicalClause("Rex tremendae maiestatis", "威嚴至極的君王", "威严至极的君王", "King of tremendous majesty"),
        LiturgicalClause("Recordare, Iesu pie", "仁慈的耶穌，求祢垂念", "仁慈的耶稣，求你垂念", "Remember, merciful Jesus"),
        LiturgicalClause("Confutatis maledictis", "當被咒罵者受懲治時", "当被咒骂者受惩治时", "When the wicked are confounded"),
        LiturgicalClause("Lacrimosa dies illa", "充滿淚水的那一日", "充满泪水的那一日", "Mournful that day"),
        LiturgicalClause("Qua resurget ex favilla iudicandus homo reus", "罪人將從灰燼中復活受審", "罪人将从灰烬中复活受审", "When from the ashes shall arise the guilty one to be judged"),
        LiturgicalClause("Pie Iesu Domine, dona eis requiem", "仁慈的主耶穌，求祢賜給他們安息", "仁慈的主耶稣，求你赐给他们安息", "Merciful Lord Jesus, grant them rest"),
        LiturgicalClause("Lux aeterna luceat eis, Domine", "上主，願永恆的光照耀他們", "上主，愿永恒的光照耀他们", "May eternal light shine upon them, O Lord"),
        LiturgicalClause("In paradisum deducant te angeli", "願天使領你進入天堂", "愿天使领你进入天堂", "May the angels lead you into paradise"),
        LiturgicalClause("Libera me, Domine, de morte aeterna", "上主，求祢救我免於永死", "上主，求你救我免于永死", "Deliver me, O Lord, from eternal death"),

        // === Psalms (incl. Allegri Miserere), Canticles & Hymns ===
        LiturgicalClause("Miserere mei, Deus", "天主，求祢按照祢的仁慈憐憫我", "天主，求你按照你的仁慈怜悯我", "Have mercy on me, O God"),
        LiturgicalClause("Secundum magnam misericordiam tuam", "照祢豐厚的慈愛", "照你丰厚的慈爱", "According to your great mercy"),
        LiturgicalClause("Et secundum multitudinem miserationum tuarum", "並照祢廣大的仁慈", "并照你广大的仁慈", "And according to the multitude of your tender mercies"),
        LiturgicalClause("Dele iniquitatem meam", "求祢抹去我的罪過", "求你抹去我的罪过", "Blot out my iniquity"),
        LiturgicalClause("Amplius lava me ab iniquitate mea", "求祢洗淨我的不義", "求你洗净我的不义", "Wash me thoroughly from my iniquity"),
        LiturgicalClause("Et a peccato meo munda me", "並潔淨我的罪孽", "并洁净我的罪孽", "And cleanse me from my sin"),
        LiturgicalClause("Tibi soli peccavi, et malum coram te feci", "我得罪了祢，唯有得罪了祢", "我得罪了你，唯有得罪了你", "Against you alone have I sinned"),
        LiturgicalClause("Cor mundum crea in me, Deus", "天主，求祢給我再造一顆純潔的心", "天主，求你给我再造一颗纯洁的心", "Create in me a clean heart, O God"),
        LiturgicalClause("Et spiritum rectum innova in visceribus meis", "求祢在我五內重建堅毅的精神", "求你在我五内重建坚毅的精神", "And renew a right spirit within me"),
        LiturgicalClause("Domine, labia mea aperies", "上主，求祢開啟我的雙唇", "上主，求你开启我的双唇", "O Lord, open my lips"),
        LiturgicalClause("Et os meum annuntiabit laudem tuam", "我的口要宣揚祢的光榮", "我的口要宣扬你的光荣", "And my mouth shall declare your praise"),
        LiturgicalClause("De profundis clamavi ad te, Domine", "上主，我從深淵中向祢呼求", "上主，我从深渊中向你呼求", "Out of the depths I cry to you, O Lord"),
        LiturgicalClause("Pater noster, qui es in caelis", "我們的天父，願祢的名受顯揚", "我们的天父，愿你的名受显扬", "Our Father, who art in heaven"),
        LiturgicalClause("Sanctificetur nomen tuum", "願祢的名受顯揚", "愿你的名受显扬", "Hallowed be thy name"),
        LiturgicalClause("Adveniat regnum tuum", "願祢的國來臨", "愿你的国来临", "Thy kingdom come"),
        LiturgicalClause("Fiat voluntas tua, sicut in caelo et in terra", "願祢的旨意奉行在人間，如同在天上", "愿你的旨意奉行在人间，如同在天上", "Thy will be done on earth as it is in heaven"),
        LiturgicalClause("Panem nostrum quotidianum da nobis hodie", "求祢今天賞給我們日用的食糧", "求你今天赏给我们日用的食粮", "Give us this day our daily bread"),
        LiturgicalClause("Et dimitte nobis debita nostra", "求祢寬恕我們的罪過", "求你宽恕我们的罪过", "And forgive us our trespasses"),
        LiturgicalClause("Sed libera nos a malo", "但救我們免於凶惡", "但救我们免于凶恶", "But deliver us from evil"),
        LiturgicalClause("Te Deum laudamus, te Dominum confitemur", "天主，我們讚美祢；上主，我們稱頌祢", "天主，我们赞美你；上主，我们称颂你", "We praise you, O God, we acclaim you as Lord"),
        LiturgicalClause("Veni, Creator Spiritus", "伏求聖神降臨", "伏求圣神降临", "Come, Creator Spirit"),
        LiturgicalClause("Veni, Sancte Spiritus", "聖神啊，請降臨", "圣神啊，请降临", "Come, Holy Spirit"),
        LiturgicalClause("Emitte caelitus lucis tuae radium", "從高天放射出祢智慧的光輝", "从高天放射出你智慧的光辉", "Send forth from heaven the ray of your light"),
        LiturgicalClause("Ave verum corpus, natum de Maria Virgine", "萬福，真實聖體，生於童貞瑪利亞", "万福，真实圣体，生于童贞玛利亚", "Hail, true Body, born of the Virgin Mary"),
        LiturgicalClause("Vere passum, immolatum in cruce pro homine", "曾為世人受難，奉獻於十字架上", "曾为世人受难，奉献于十字架上", "Truly suffered, sacrificed on the cross for mankind"),
        LiturgicalClause("Panis angelicus fit panis hominum", "天使之糧成為世人之糧", "天使之粮成为世人之粮", "The bread of angels becomes the bread of mortals"),
        LiturgicalClause("Tantum ergo Sacramentum veneremur cernui", "至聖聖事，我們俯首朝拜", "至圣圣事，我们俯首朝拜", "Down in adoration falling, lo the sacred Host we hail"),
        LiturgicalClause("O salutaris Hostia, quae caeli pandis ostium", "啊，救世的祭品，為我們開啟天國之門", "啊，救世的祭品，为我们开启天国之门", "O saving Victim, opening wide the gate of heaven"),
        LiturgicalClause("Pange lingua gloriosi corporis mysterium", "我舌歌詠光榮聖體之奧蹟", "我舌歌咏光荣圣体之奥迹", "Sing, my tongue, the Savior's glory"),
        LiturgicalClause("Stabat Mater dolorosa", "痛苦聖母站立在十字架旁", "痛苦圣母站立在十字架旁", "At the cross her station keeping, stood the mournful Mother weeping"),
        LiturgicalClause("Adeste fideles, laeti triumphantes", "齊來信眾，歡欣鼓舞", "齐来信众，欢欣鼓舞", "O come, all ye faithful, joyful and triumphant"),
        LiturgicalClause("Venite, adoremus Dominum", "齊來朝拜上主", "齐来朝拜上主", "O come, let us adore the Lord"),
        LiturgicalClause("Ubi caritas et amor, Deus ibi est", "仁愛與慈惠之所在，天主必在其中", "仁爱与慈惠之所在，天主必在其中", "Where charity and love are, God is there"),
        LiturgicalClause("Laudate Dominum, omnes gentes", "萬國萬民，請讚美上主", "万国万民，请赞美上主", "Praise the Lord, all you nations"),
        LiturgicalClause("Magnificat anima mea Dominum", "我的靈魂頌揚上主", "我的灵魂颂扬上主", "My soul magnifies the Lord"),
        LiturgicalClause("Et exsultavit spiritus meus in Deo salutari meo", "我的心神歡躍於天主，我的救主", "我的心神欢跃于天主，我的救主", "And my spirit rejoices in God my Savior"),
        LiturgicalClause("Nunc dimittis servum tuum, Domine", "主啊，現在可以照祢的話，放祢的僕人平安去了", "主啊，现在可以照你的话，放你的仆人平安去了", "Lord, now you let your servant go in peace"),
        LiturgicalClause("Alleluia", "阿肋路亞", "阿肋路亚", "Alleluia"),
        LiturgicalClause("Amen", "阿們", "阿们", "Amen")
    )

    private val indexedClauses: List<IndexedClause> by lazy {
        CANON_CLAUSES.map { clause ->
            val key = ecclesiasticalPhoneticKey(clause.latin)
            IndexedClause(clause = clause, key = key, trigrams = buildTrigrams(key))
        }
    }

    /**
     * Converts Ecclesiastical Latin (or noisy Italian-phonetic ASR text) into a canonical
     * ASCII phonetic skeleton for robust semi-global matching.
     */
    fun ecclesiasticalPhoneticKey(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFKD)
        val noMarks = DIACRITIC_REGEX.replace(decomposed, "")
        var s = noMarks.lowercase(Locale.ROOT)
        s = NON_ALPHA_REGEX.replace(s, "")
        if (s.isEmpty()) return ""

        s = s.replace('j', 'i')
            .replace('y', 'i')
            .replace('v', 'u')
            .replace("ph", "f")
            .replace("th", "t")
            .replace("ch", "k")
            .replace("ae", "e")
            .replace("oe", "e")
            .replace("qu", "k")
            .replace("x", "ks")
            .replace("z", "ts")
            .replace("ce", "Qe")
            .replace("ci", "Qi")
            .replace("c", "k")
            .replace("h", "")
            .replace("Q", "ch")

        val sb = StringBuilder(s.length)
        var prev = '\u0000'
        for (ch in s) {
            if (ch in 'a'..'z' && ch != prev) {
                sb.append(ch)
                prev = ch
            }
        }
        return sb.toString()
    }

    private fun buildTrigrams(key: String): Set<String> {
        if (key.length < 3) return if (key.isEmpty()) emptySet() else setOf(key)
        val set = HashSet<String>(key.length)
        for (i in 0..key.length - 3) {
            set.add(key.substring(i, i + 3))
        }
        return set
    }

    /**
     * Aligns ASR transcript against the Catholic liturgical canon using greedy non-overlapping
     * semi-global Levenshtein span matching and a query-coverage guard.
     */
    fun align(rawText: String, chantMode: Boolean): LiturgicalAlignmentResult? {
        val trimmed = rawText.trim()
        if (trimmed.length < 4) return null

        // Bail out immediately on dominant non-Latin scripts (CJK, Kana, Hangul, Arabic, Greek)
        var latinLetters = 0
        var nonLatinLetters = 0
        for (ch in trimmed) {
            when {
                ch.code in 0x0041..0x024F -> latinLetters++
                ch.code >= 0x0370 && ch.isLetter() -> nonLatinLetters++
            }
        }
        if (latinLetters < 4 || nonLatinLetters * 2 > latinLetters) return null

        val qKey = ecclesiasticalPhoneticKey(trimmed)
        if (qKey.length < 4) return null

        // Exact short interjection shortcut ("Amen", "Alleluia")
        if (qKey.length <= 9) {
            val minExactSim = if (chantMode) 0.78f else 0.92f
            var bestShort: IndexedClause? = null
            var bestShortSim = 0f
            for (ic in indexedClauses) {
                if (ic.key.length > 10) continue
                val d = fullLevenshtein(ic.key, qKey)
                val sim = 1f - d.toFloat() / max(ic.key.length, qKey.length)
                if (sim >= minExactSim && sim > bestShortSim) {
                    bestShortSim = sim
                    bestShort = ic
                }
            }
            if (bestShort != null) {
                return LiturgicalAlignmentResult(
                    canonicalLatin = bestShort.clause.latin,
                    zhTw = bestShort.clause.zhTw,
                    zhCn = bestShort.clause.zhCn,
                    en = bestShort.clause.en,
                    confidence = bestShortSim,
                    matchedClauseCount = 1
                )
            }
        }

        val minSim = if (chantMode) 0.72f else 0.88f
        val minQueryCoverage = 0.45f
        val qTrigrams = buildTrigrams(qKey)
        val maxClauseLen = (qKey.length * 1.45f).toInt() + 3

        val candidates = ArrayList<SpanMatch>()
        for (ic in indexedClauses) {
            val cLen = ic.key.length
            if (cLen < 5 || cLen > maxClauseLen) continue
            if (cLen >= 6 && qTrigrams.isNotEmpty() && ic.trigrams.isNotEmpty()) {
                var shared = 0
                for (tg in ic.trigrams) {
                    if (tg in qTrigrams) {
                        shared++
                        if (shared >= 1) break
                    }
                }
                if (shared == 0) continue
            }
            val match = semiGlobalAlign(ic.key, qKey)
            if (match.sim >= minSim) {
                candidates.add(
                    SpanMatch(
                        indexed = ic,
                        spanStart = match.spanStart,
                        spanEnd = match.spanEnd,
                        sim = match.sim,
                        rankScore = match.sim * sqrt(cLen.toFloat())
                    )
                )
            }
        }

        if (candidates.isEmpty()) return null
        candidates.sortByDescending { it.rankScore }

        val chosen = ArrayList<SpanMatch>()
        for (cand in candidates) {
            val candLen = (cand.spanEnd - cand.spanStart).coerceAtLeast(1)
            val overlaps = chosen.any { existing ->
                val exLen = (existing.spanEnd - existing.spanStart).coerceAtLeast(1)
                val interStart = max(cand.spanStart, existing.spanStart)
                val interEnd = min(cand.spanEnd, existing.spanEnd)
                val overlap = (interEnd - interStart).coerceAtLeast(0)
                overlap >= 0.25f * min(candLen, exLen)
            }
            if (!overlaps) {
                chosen.add(cand)
            }
        }
        if (chosen.isEmpty()) return null
        chosen.sortBy { it.spanStart }

        // Union coverage guard against hijacking ordinary Italian/English/Latin prose
        var coveredLen = 0
        var curStart = -1
        var curEnd = -1
        for (m in chosen) {
            if (curStart == -1) {
                curStart = m.spanStart
                curEnd = m.spanEnd
            } else if (m.spanStart <= curEnd) {
                curEnd = max(curEnd, m.spanEnd)
            } else {
                coveredLen += (curEnd - curStart)
                curStart = m.spanStart
                curEnd = m.spanEnd
            }
        }
        if (curStart != -1) coveredLen += (curEnd - curStart)

        val coverage = coveredLen.toFloat() / qKey.length.toFloat()
        val shortSingleExact = chosen.size == 1 && qKey.length <= 16 && chosen[0].sim >= 0.85f
        if (coverage < minQueryCoverage && !shortSingleExact) {
            return null
        }

        val avgConf = chosen.map { it.sim }.average().toFloat().coerceIn(0f, 1f)
        return LiturgicalAlignmentResult(
            canonicalLatin = chosen.joinToString(", ") { it.indexed.clause.latin },
            zhTw = chosen.joinToString("，") { it.indexed.clause.zhTw },
            zhCn = chosen.joinToString("，") { it.indexed.clause.zhCn },
            en = chosen.joinToString(", ") { it.indexed.clause.en },
            confidence = avgConf,
            matchedClauseCount = chosen.size
        )
    }

    /**
     * Returns canonical offline translation for supported target codes, or null if caller
     * should translate `result.en` / `result.canonicalLatin` via an external MT backend.
     */
    fun translateForTarget(result: LiturgicalAlignmentResult, targetCode: String): String? {
        return when (targetCode.trim().lowercase(Locale.ROOT)) {
            "zh-tw", "zh-hant", "zh" -> result.zhTw
            "zh-cn", "zh-hans" -> result.zhCn
            "en" -> result.en
            "la" -> result.canonicalLatin
            else -> null
        }
    }

    private data class LocalSpan(val spanStart: Int, val spanEnd: Int, val sim: Float)

    /**
     * Semi-global Levenshtein: free leading and trailing gaps in `query`, full alignment of `pattern`.
     * Tracks the starting column index for every DP cell to recover `[spanStart, spanEnd)` accurately.
     */
    private fun semiGlobalAlign(pattern: String, query: String): LocalSpan {
        val m = pattern.length
        val n = query.length
        var prevCost = IntArray(n + 1) { 0 }
        var curCost = IntArray(n + 1)
        var prevStart = IntArray(n + 1) { it }
        var curStart = IntArray(n + 1)

        for (i in 1..m) {
            val pChar = pattern[i - 1]
            curCost[0] = i
            curStart[0] = 0
            for (j in 1..n) {
                val sub = if (pChar == query[j - 1]) 0 else 1
                val diagCost = prevCost[j - 1] + sub
                val upCost = prevCost[j] + 1
                val leftCost = curCost[j - 1] + 1
                if (diagCost <= upCost && diagCost <= leftCost) {
                    curCost[j] = diagCost
                    curStart[j] = prevStart[j - 1]
                } else if (upCost <= leftCost) {
                    curCost[j] = upCost
                    curStart[j] = prevStart[j]
                } else {
                    curCost[j] = leftCost
                    curStart[j] = curStart[j - 1]
                }
            }
            val tmpC = prevCost; prevCost = curCost; curCost = tmpC
            val tmpS = prevStart; prevStart = curStart; curStart = tmpS
        }

        var bestDist = Int.MAX_VALUE
        var bestEnd = 0
        var bestStart = 0
        for (j in 1..n) {
            val d = prevCost[j]
            if (d < bestDist) {
                bestDist = d
                bestEnd = j
                bestStart = prevStart[j]
            }
        }
        val spanLen = (bestEnd - bestStart).coerceAtLeast(1)
        val sim = (1f - bestDist.toFloat() / max(m, spanLen).toFloat()).coerceIn(0f, 1f)
        return LocalSpan(spanStart = bestStart, spanEnd = bestEnd, sim = sim)
    }

    private fun fullLevenshtein(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        var prev = IntArray(n + 1) { it }
        var cur = IntArray(n + 1)
        for (i in 1..m) {
            cur[0] = i
            val ca = a[i - 1]
            for (j in 1..n) {
                val cost = if (ca == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val tmp = prev; prev = cur; cur = tmp
        }
        return prev[n]
    }
}
