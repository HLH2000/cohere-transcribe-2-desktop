import Foundation

/// A single breath-group clause in the Catholic liturgical sacred chant canon.
public struct LiturgicalClause: Equatable, Sendable {
    public let latin: String
    public let zhTw: String
    public let zhCn: String
    public let en: String

    public init(latin: String, zhTw: String, zhCn: String, en: String) {
        self.latin = latin
        self.zhTw = zhTw
        self.zhCn = zhCn
        self.en = en
    }
}

/// Canonical alignment result matching noisy Ecclesiastical-Latin ASR output to verified
/// liturgical text and official Taiwan Catholic translations.
public struct LiturgicalAlignmentResult: Equatable, Sendable {
    public let canonicalLatin: String
    public let zhTw: String
    public let zhCn: String
    public let en: String
    public let confidence: Float
    public let matchedClauseCount: Int

    public init(
        canonicalLatin: String,
        zhTw: String,
        zhCn: String,
        en: String,
        confidence: Float,
        matchedClauseCount: Int
    ) {
        self.canonicalLatin = canonicalLatin
        self.zhTw = zhTw
        self.zhCn = zhCn
        self.en = en
        self.confidence = confidence
        self.matchedClauseCount = matchedClauseCount
    }
}

/// Pure-Swift clause-level phonetic liturgical chant aligner (~130 breath-group clauses).
/// Mirrors `LiturgicalChantAligner.kt` with Ecclesiastical-Latin phonetic normalization,
/// trigram pre-filtering, semi-global Levenshtein alignment, greedy non-overlapping span
/// selection, and query coverage guard.
public enum LiturgicalChantAligner {

    private struct IndexedClause {
        let clause: LiturgicalClause
        let keyBytes: [UInt8]
        let trigrams: Set<String>
    }

    private struct SpanMatch {
        let indexed: IndexedClause
        let spanStart: Int
        let spanEnd: Int
        let sim: Float
        let rankScore: Float
    }

    private struct LocalSpan {
        let spanStart: Int
        let spanEnd: Int
        let sim: Float
    }

    public static let canonClauses: [LiturgicalClause] = [
        // === Mass Ordinaries: Kyrie ===
        LiturgicalClause(latin: "Kyrie eleison", zhTw: "上主，求祢垂憐", zhCn: "上主，求你垂怜", en: "Lord, have mercy"),
        LiturgicalClause(latin: "Christe eleison", zhTw: "基督，求祢垂憐", zhCn: "基督，求你垂怜", en: "Christ, have mercy"),

        // === Mass Ordinaries: Gloria ===
        LiturgicalClause(latin: "Gloria in excelsis Deo", zhTw: "光榮歸於至高之天主", zhCn: "光荣归于至高之天主", en: "Glory to God in the highest"),
        LiturgicalClause(latin: "Et in terra pax hominibus bonae voluntatis", zhTw: "主愛的人在世享平安", zhCn: "主爱的人在世享平安", en: "And on earth peace to people of good will"),
        LiturgicalClause(latin: "Laudamus te", zhTw: "我們讚美祢", zhCn: "我们赞美你", en: "We praise you"),
        LiturgicalClause(latin: "Benedicimus te", zhTw: "我們稱頌祢", zhCn: "我们称颂你", en: "We bless you"),
        LiturgicalClause(latin: "Adoramus te", zhTw: "我們朝拜祢", zhCn: "我们朝拜你", en: "We adore you"),
        LiturgicalClause(latin: "Glorificamus te", zhTw: "我們顯揚祢", zhCn: "我们显扬你", en: "We glorify you"),
        LiturgicalClause(latin: "Gratias agimus tibi propter magnam gloriam tuam", zhTw: "我們感謝祢，為了祢無上的光榮", zhCn: "我们感谢你，为了你无上的光荣", en: "We give you thanks for your great glory"),
        LiturgicalClause(latin: "Domine Deus, Rex caelestis, Deus Pater omnipotens", zhTw: "主、天主、天上的君王、全能的天主聖父", zhCn: "主、天主、天上的君王、全能的天主圣父", en: "Lord God, heavenly King, O God, almighty Father"),
        LiturgicalClause(latin: "Domine Fili unigenite, Iesu Christe", zhTw: "主、獨生子耶穌基督", zhCn: "主、独生子耶稣基督", en: "Lord Jesus Christ, Only Begotten Son"),
        LiturgicalClause(latin: "Domine Deus, Agnus Dei, Filius Patris", zhTw: "主、天主、天主的羔羊，聖父之子", zhCn: "主、天主、天主的羔羊，圣父之子", en: "Lord God, Lamb of God, Son of the Father"),
        LiturgicalClause(latin: "Qui tollis peccata mundi, miserere nobis", zhTw: "除免世罪者，求祢垂憐我們", zhCn: "除免世罪者，求你垂怜我们", en: "You take away the sins of the world, have mercy on us"),
        LiturgicalClause(latin: "Qui tollis peccata mundi, suscipe deprecationem nostram", zhTw: "除免世罪者，求祢俯聽我們的祈禱", zhCn: "除免世罪者，求你俯听我们的祈祷", en: "You take away the sins of the world, receive our prayer"),
        LiturgicalClause(latin: "Qui sedes ad dexteram Patris, miserere nobis", zhTw: "坐在聖父之右者，求祢垂憐我們", zhCn: "坐在圣父之右者，求你垂怜我们", en: "You are seated at the right hand of the Father, have mercy on us"),
        LiturgicalClause(latin: "Quoniam tu solus Sanctus, tu solus Dominus", zhTw: "因為只有祢是聖的，只有祢是主", zhCn: "因为只有你是圣的，只有你是主", en: "For you alone are the Holy One, you alone are the Lord"),
        LiturgicalClause(latin: "Tu solus Altissimus, Iesu Christe", zhTw: "只有祢是至高無上的，耶穌基督", zhCn: "只有你是至高无上的，耶稣基督", en: "You alone are the Most High, Jesus Christ"),
        LiturgicalClause(latin: "Cum Sancto Spiritu in gloria Dei Patris", zhTw: "祢和聖神同享天主聖父的光榮", zhCn: "你和圣神同享天主圣父的光荣", en: "With the Holy Spirit, in the glory of God the Father"),

        // === Mass Ordinaries: Credo ===
        LiturgicalClause(latin: "Credo in unum Deum, Patrem omnipotentem", zhTw: "我信唯一的天主，全能的聖父", zhCn: "我信唯一的天主，全能的圣父", en: "I believe in one God, the Father almighty"),
        LiturgicalClause(latin: "Factorem caeli et terrae, visibilium omnium et invisibilium", zhTw: "天地萬物，無論有形無形，都是祂所創造的", zhCn: "天地万物，无论有形无形，都是他所创造的", en: "Maker of heaven and earth, of all things visible and invisible"),
        LiturgicalClause(latin: "Et in unum Dominum Iesum Christum, Filium Dei unigenitum", zhTw: "我信唯一的主、耶穌基督、天主的獨生子", zhCn: "我信唯一的主、耶稣基督、天主的独生子", en: "I believe in one Lord Jesus Christ, the Only Begotten Son of God"),
        LiturgicalClause(latin: "Deum de Deo, lumen de lumine, Deum verum de Deo vero", zhTw: "出自天主的天主，出自光明的光明，出自真天主的真天主", zhCn: "出自天主的天主，出自光明的光明，出自真天主的真天主", en: "God from God, Light from Light, true God from true God"),
        LiturgicalClause(latin: "Et incarnatus est de Spiritu Sancto ex Maria Virgine", zhTw: "因聖神由童貞瑪利亞取得肉軀", zhCn: "因圣神由童贞玛利亚取得肉躯", en: "By the Holy Spirit was incarnate of the Virgin Mary"),
        LiturgicalClause(latin: "Crucifixus etiam pro nobis sub Pontio Pilato", zhTw: "祂在般雀比拉多執政時，為我們被釘在十字架上", zhCn: "他在般雀比拉多执政时，为我们被钉在十字架上", en: "For our sake he was crucified under Pontius Pilate"),
        LiturgicalClause(latin: "Et resurrexit tertia die, secundum Scripturas", zhTw: "照聖經所載，第三天復活了", zhCn: "照圣经所载，第三天复活了", en: "And rose again on the third day in accordance with the Scriptures"),
        LiturgicalClause(latin: "Et in Spiritum Sanctum, Dominum et vivificantem", zhTw: "我信聖神，祂是主及賦予生命者", zhCn: "我信圣神，他是主及赋予生命者", en: "I believe in the Holy Spirit, the Lord, the giver of life"),
        LiturgicalClause(latin: "Confiteor unum baptisma in remissionem peccatorum", zhTw: "我承認赦罪的聖洗，只有一個", zhCn: "我承认赦罪的圣洗，只有一个", en: "I confess one Baptism for the forgiveness of sins"),
        LiturgicalClause(latin: "Et exspecto resurrectionem mortuorum, et vitam venturi saeculi", zhTw: "我期待死人的復活，及來世的生命", zhCn: "我期待死人的复活，及来世的生命", en: "I look forward to the resurrection of the dead and the life of the world to come"),

        // === Mass Ordinaries: Sanctus & Benedictus ===
        LiturgicalClause(latin: "Sanctus, Sanctus, Sanctus, Dominus Deus Sabaoth", zhTw: "聖、聖、聖，上主、萬軍的天主", zhCn: "圣、圣、圣，上主、万军的天主", en: "Holy, Holy, Holy Lord God of hosts"),
        LiturgicalClause(latin: "Pleni sunt caeli et terra gloria tua", zhTw: "祢的光榮充滿天地", zhCn: "你的光荣充满天地", en: "Heaven and earth are full of your glory"),
        LiturgicalClause(latin: "Hosanna in excelsis", zhTw: "歡呼之聲，響徹雲霄", zhCn: "欢呼之声，响彻云霄", en: "Hosanna in the highest"),
        LiturgicalClause(latin: "Benedictus qui venit in nomine Domini", zhTw: "奉上主之名而來的，當受讚美", zhCn: "奉上主之名而来的，当受赞美", en: "Blessed is he who comes in the name of the Lord"),

        // === Mass Ordinaries: Agnus Dei ===
        LiturgicalClause(latin: "Agnus Dei, qui tollis peccata mundi", zhTw: "除免世罪的天主羔羊", zhCn: "除免世罪的天主羔羊", en: "Lamb of God, you take away the sins of the world"),
        LiturgicalClause(latin: "Miserere nobis", zhTw: "求祢垂憐我們", zhCn: "求你垂怜我们", en: "Have mercy on us"),
        LiturgicalClause(latin: "Dona nobis pacem", zhTw: "求祢賜給我們平安", zhCn: "求你赐给我们平安", en: "Grant us peace"),

        // === Mass Dialogues & Doxology ===
        LiturgicalClause(latin: "Dominus vobiscum", zhTw: "願主與你們同在", zhCn: "愿主与你们同在", en: "The Lord be with you"),
        LiturgicalClause(latin: "Et cum spiritu tuo", zhTw: "也與你的心靈同在", zhCn: "也与你的心灵同在", en: "And with your spirit"),
        LiturgicalClause(latin: "Sursum corda", zhTw: "請舉心向上", zhCn: "请举心向上", en: "Lift up your hearts"),
        LiturgicalClause(latin: "Habemus ad Dominum", zhTw: "我們全心歸向上主", zhCn: "我们全心归向上主", en: "We lift them up to the Lord"),
        LiturgicalClause(latin: "Gratias agamus Domino Deo nostro", zhTw: "請大家感謝主、我們的天主", zhCn: "请大家感谢主、我们的天主", en: "Let us give thanks to the Lord our God"),
        LiturgicalClause(latin: "Dignum et iustum est", zhTw: "這是理所當然的", zhCn: "这是理所当然的", en: "It is right and just"),
        LiturgicalClause(latin: "Ite, missa est", zhTw: "彌撒禮成", zhCn: "弥撒礼成", en: "Go forth, the Mass is ended"),
        LiturgicalClause(latin: "Deo gratias", zhTw: "感謝天主", zhCn: "感谢天主", en: "Thanks be to God"),
        LiturgicalClause(latin: "Gloria Patri, et Filio, et Spiritui Sancto", zhTw: "願光榮歸於父、及子、及聖神", zhCn: "愿光荣归于父、及子、及圣神", en: "Glory be to the Father, and to the Son, and to the Holy Spirit"),
        LiturgicalClause(latin: "Sicut erat in principio, et nunc, et semper", zhTw: "起初如何，今日亦然，直到永遠", zhCn: "起初如何，今日亦然，直到永远", en: "As it was in the beginning, is now, and ever shall be"),
        LiturgicalClause(latin: "Et in saecula saeculorum", zhTw: "世世無盡", zhCn: "世世无尽", en: "World without end"),

        // === Marian Antiphons & Prayers ===
        LiturgicalClause(latin: "Ave Maria, gratia plena", zhTw: "萬福瑪利亞，滿被聖寵者", zhCn: "万福玛利亚，满被圣宠者", en: "Hail Mary, full of grace"),
        LiturgicalClause(latin: "Dominus tecum", zhTw: "主與爾偕焉", zhCn: "主与尔偕焉", en: "The Lord is with thee"),
        LiturgicalClause(latin: "Benedicta tu in mulieribus", zhTw: "女中爾為讚美", zhCn: "女中尔为赞美", en: "Blessed art thou among women"),
        LiturgicalClause(latin: "Et benedictus fructus ventris tui, Iesus", zhTw: "爾胎子耶穌，並為讚美", zhCn: "尔胎子耶稣，并为赞美", en: "And blessed is the fruit of thy womb, Jesus"),
        LiturgicalClause(latin: "Sancta Maria, Mater Dei", zhTw: "天主聖母瑪利亞", zhCn: "天主圣母玛利亚", en: "Holy Mary, Mother of God"),
        LiturgicalClause(latin: "Ora pro nobis peccatoribus", zhTw: "為我等罪人，今祈天主", zhCn: "为我等罪人，今祈天主", en: "Pray for us sinners"),
        LiturgicalClause(latin: "Nunc et in hora mortis nostrae", zhTw: "及我等死候", zhCn: "及我等死候", en: "Now and at the hour of our death"),
        LiturgicalClause(latin: "Alma Redemptoris Mater", zhTw: "至仁救主之聖母", zhCn: "至仁救主之圣母", en: "Loving Mother of the Redeemer"),
        LiturgicalClause(latin: "Quae pervia caeli porta manes", zhTw: "常為天門之啟", zhCn: "常为天门之启", en: "Who remainest the ever-open gate of heaven"),
        LiturgicalClause(latin: "Et stella maris, succurre cadenti", zhTw: "海星啊，請扶助跌倒的我們", zhCn: "海星啊，请扶助跌倒的我们", en: "And star of the sea, aid the falling"),
        LiturgicalClause(latin: "Surgere qui curat populo", zhTw: "振拔渴望復起的人民", zhCn: "振拔渴望复起的人民", en: "The people who strive to rise"),
        LiturgicalClause(latin: "Tu quae genuisti, natura mirante, tuum sanctum Genitorem", zhTw: "萬物驚嘆於妳竟生了創造妳的聖父", zhCn: "万物惊叹于你竟生了创造你的圣父", en: "You who gave birth, while nature marveled, to your holy Creator"),
        LiturgicalClause(latin: "Virgo prius ac posterius", zhTw: "終身童貞之聖母", zhCn: "终身童贞之圣母", en: "Virgin before and after"),
        LiturgicalClause(latin: "Gabrielis ab ore sumens illud Ave", zhTw: "從加俾額爾口中領受了萬福", zhCn: "从加俾额尔口中领受了万福", en: "Receiving that Ave from Gabriel's mouth"),
        LiturgicalClause(latin: "Peccatorum miserere", zhTw: "求妳垂憐罪人", zhCn: "求你垂怜罪人", en: "Have mercy on us sinners"),
        LiturgicalClause(latin: "Salve, Regina, Mater misericordiae", zhTw: "申爾福，天主聖母，仁慈之母", zhCn: "申尔福，天主圣母，仁慈之母", en: "Hail, holy Queen, Mother of mercy"),
        LiturgicalClause(latin: "Vita, dulcedo, et spes nostra, salve", zhTw: "我等之生命、我等之飴、我等之望", zhCn: "我等之生命、我等之饴、我等之望", en: "Our life, our sweetness, and our hope"),
        LiturgicalClause(latin: "Ad te clamamus, exsules filii Hevae", zhTw: "旅居人世，厄娃子孫，哀懇爾前", zhCn: "旅居人世，厄娃子孙，哀恳尔前", en: "To thee do we cry, poor banished children of Eve"),
        LiturgicalClause(latin: "Ad te suspiramus, gementes et flentes in hac lacrimarum valle", zhTw: "涕泣悲號，懇祈爾前於此淚谷", zhCn: "涕泣悲号，恳祈尔前于此泪谷", en: "To thee do we send up our sighs, mourning and weeping in this valley of tears"),
        LiturgicalClause(latin: "Eia ergo, advocata nostra", zhTw: "嗚呼，我等之主保", zhCn: "呜呼，我等之主保", en: "Turn then, most gracious advocate"),
        LiturgicalClause(latin: "Illos tuos misericordes oculos ad nos converte", zhTw: "求爾憐視，顧我等也", zhCn: "求尔怜视，顾我等也", en: "Thine eyes of mercy toward us"),
        LiturgicalClause(latin: "Et Iesum, benedictum fructum ventris tui", zhTw: "並於此流徙之後，賜我等見爾胎之聖子耶穌", zhCn: "并于此流徙之后，赐我等见尔胎之圣子耶稣", en: "And after this our exile, show unto us the blessed fruit of thy womb, Jesus"),
        LiturgicalClause(latin: "O clemens, O pia, O dulcis Virgo Maria", zhTw: "於戲，寬哉，仁哉，甘哉，卒世童貞瑪利亞", zhCn: "于戏，宽哉，仁哉，甘哉，卒世童贞玛利亚", en: "O clement, O loving, O sweet Virgin Mary"),
        LiturgicalClause(latin: "Regina caeli, laetare, alleluia", zhTw: "天上母后，歡樂吧！阿肋路亞", zhCn: "天上母后，欢乐吧！阿肋路亚", en: "Queen of Heaven, rejoice, alleluia"),
        LiturgicalClause(latin: "Quia quem meruisti portare, alleluia", zhTw: "因為妳曾堪當懷孕的，阿肋路亞", zhCn: "因为你曾堪当怀孕的，阿肋路亚", en: "For he whom you did merit to bear, alleluia"),
        LiturgicalClause(latin: "Resurrexit, sicut dixit, alleluia", zhTw: "祂已照所說的復活了，阿肋路亞", zhCn: "他已照所说的复活了，阿肋路亚", en: "Has risen, as he said, alleluia"),
        LiturgicalClause(latin: "Ave, Regina caelorum", zhTw: "萬福，天上之母后", zhCn: "万福，天上之母后", en: "Hail, Queen of Heaven"),
        LiturgicalClause(latin: "Ave, Domina Angelorum", zhTw: "萬福，天使之后", zhCn: "万福，天使之后", en: "Hail, Lady of Angels"),
        LiturgicalClause(latin: "Sub tuum praesidium confugimus, sancta Dei Genetrix", zhTw: "天主聖母，我們投奔到妳的庇護之下", zhCn: "天主圣母，我们投奔到你的庇护之下", en: "We fly to your patronage, O holy Mother of God"),

        // === Requiem & Dies Irae ===
        LiturgicalClause(latin: "Requiem aeternam dona eis, Domine", zhTw: "上主，求祢賜給他們永遠的安息", zhCn: "上主，求你赐给他们永远的安息", en: "Eternal rest grant unto them, O Lord"),
        LiturgicalClause(latin: "Et lux perpetua luceat eis", zhTw: "並以永恆的光輝照耀他們", zhCn: "并以永恒的光辉照耀他们", en: "And let perpetual light shine upon them"),
        LiturgicalClause(latin: "Requiescant in pace", zhTw: "願他們安息主懷", zhCn: "愿他们安息主怀", en: "May they rest in peace"),
        LiturgicalClause(latin: "Dies irae, dies illa", zhTw: "震怒之日，那一日", zhCn: "震怒之日，那一日", en: "Day of wrath and doom impending"),
        LiturgicalClause(latin: "Solvet saeclum in favilla", zhTw: "世界將化為灰燼", zhCn: "世界将化为灰烬", en: "Will dissolve the world in ashes"),
        LiturgicalClause(latin: "Teste David cum Sibylla", zhTw: "如達味與西比拉所證", zhCn: "如达味与西比拉所证", en: "As David and the Sibyl testify"),
        LiturgicalClause(latin: "Quantus tremor est futurus", zhTw: "屆時人心何等戰慄", zhCn: "届时人心何等战栗", en: "What dread there will be"),
        LiturgicalClause(latin: "Quando iudex est venturus", zhTw: "當審判者降臨之時", zhCn: "当审判者降临之时", en: "When the judge shall come"),
        LiturgicalClause(latin: "Tuba mirum spargens sonum", zhTw: "奇妙的號角聲響徹四方", zhCn: "奇妙的号角声响彻四方", en: "The trumpet, scattering a wondrous sound"),
        LiturgicalClause(latin: "Rex tremendae maiestatis", zhTw: "威嚴至極的君王", zhCn: "威严至极的君王", en: "King of tremendous majesty"),
        LiturgicalClause(latin: "Recordare, Iesu pie", zhTw: "仁慈的耶穌，求祢垂念", zhCn: "仁慈的耶稣，求你垂念", en: "Remember, merciful Jesus"),
        LiturgicalClause(latin: "Confutatis maledictis", zhTw: "當被咒罵者受懲治時", zhCn: "当被咒骂者受惩治时", en: "When the wicked are confounded"),
        LiturgicalClause(latin: "Lacrimosa dies illa", zhTw: "充滿淚水的那一日", zhCn: "充满泪水的那一日", en: "Mournful that day"),
        LiturgicalClause(latin: "Qua resurget ex favilla iudicandus homo reus", zhTw: "罪人將從灰燼中復活受審", zhCn: "罪人将从灰烬中复活受审", en: "When from the ashes shall arise the guilty one to be judged"),
        LiturgicalClause(latin: "Pie Iesu Domine, dona eis requiem", zhTw: "仁慈的主耶穌，求祢賜給他們安息", zhCn: "仁慈的主耶稣，求你赐给他们安息", en: "Merciful Lord Jesus, grant them rest"),
        LiturgicalClause(latin: "Lux aeterna luceat eis, Domine", zhTw: "上主，願永恆的光照耀他們", zhCn: "上主，愿永恒的光照耀他们", en: "May eternal light shine upon them, O Lord"),
        LiturgicalClause(latin: "In paradisum deducant te angeli", zhTw: "願天使領你進入天堂", zhCn: "愿天使领你进入天堂", en: "May the angels lead you into paradise"),
        LiturgicalClause(latin: "Libera me, Domine, de morte aeterna", zhTw: "上主，求祢救我免於永死", zhCn: "上主，求你救我免于永死", en: "Deliver me, O Lord, from eternal death"),

        // === Psalms (incl. Allegri Miserere), Canticles & Hymns ===
        LiturgicalClause(latin: "Miserere mei, Deus", zhTw: "天主，求祢按照祢的仁慈憐憫我", zhCn: "天主，求你按照你的仁慈怜悯我", en: "Have mercy on me, O God"),
        LiturgicalClause(latin: "Secundum magnam misericordiam tuam", zhTw: "照祢豐厚的慈愛", zhCn: "照你丰厚的慈爱", en: "According to your great mercy"),
        LiturgicalClause(latin: "Et secundum multitudinem miserationum tuarum", zhTw: "並照祢廣大的仁慈", zhCn: "并照你广大的仁慈", en: "And according to the multitude of your tender mercies"),
        LiturgicalClause(latin: "Dele iniquitatem meam", zhTw: "求祢抹去我的罪過", zhCn: "求你抹去我的罪过", en: "Blot out my iniquity"),
        LiturgicalClause(latin: "Amplius lava me ab iniquitate mea", zhTw: "求祢洗淨我的不義", zhCn: "求你洗净我的不义", en: "Wash me thoroughly from my iniquity"),
        LiturgicalClause(latin: "Et a peccato meo munda me", zhTw: "並潔淨我的罪孽", zhCn: "并洁净我的罪孽", en: "And cleanse me from my sin"),
        LiturgicalClause(latin: "Tibi soli peccavi, et malum coram te feci", zhTw: "我得罪了祢，唯有得罪了祢", zhCn: "我得罪了你，唯有得罪了你", en: "Against you alone have I sinned"),
        LiturgicalClause(latin: "Cor mundum crea in me, Deus", zhTw: "天主，求祢給我再造一顆純潔的心", zhCn: "天主，求你给我再造一颗纯洁的心", en: "Create in me a clean heart, O God"),
        LiturgicalClause(latin: "Et spiritum rectum innova in visceribus meis", zhTw: "求祢在我五內重建堅毅的精神", zhCn: "求你在我五内重建坚毅的精神", en: "And renew a right spirit within me"),
        LiturgicalClause(latin: "Domine, labia mea aperies", zhTw: "上主，求祢開啟我的雙唇", zhCn: "上主，求你开启我的双唇", en: "O Lord, open my lips"),
        LiturgicalClause(latin: "Et os meum annuntiabit laudem tuam", zhTw: "我的口要宣揚祢的光榮", zhCn: "我的口要宣扬你的光荣", en: "And my mouth shall declare your praise"),
        LiturgicalClause(latin: "De profundis clamavi ad te, Domine", zhTw: "上主，我從深淵中向祢呼求", zhCn: "上主，我从深渊中向你呼求", en: "Out of the depths I cry to you, O Lord"),
        LiturgicalClause(latin: "Pater noster, qui es in caelis", zhTw: "我們的天父，願祢的名受顯揚", zhCn: "我们的天父，愿你的名受显扬", en: "Our Father, who art in heaven"),
        LiturgicalClause(latin: "Sanctificetur nomen tuum", zhTw: "願祢的名受顯揚", zhCn: "愿你的名受显扬", en: "Hallowed be thy name"),
        LiturgicalClause(latin: "Adveniat regnum tuum", zhTw: "願祢的國來臨", zhCn: "愿你的国来临", en: "Thy kingdom come"),
        LiturgicalClause(latin: "Fiat voluntas tua, sicut in caelo et in terra", zhTw: "願祢的旨意奉行在人間，如同在天上", zhCn: "愿你的旨意奉行在人间，如同在天上", en: "Thy will be done on earth as it is in heaven"),
        LiturgicalClause(latin: "Panem nostrum quotidianum da nobis hodie", zhTw: "求祢今天賞給我們日用的食糧", zhCn: "求你今天赏给我们日用的食粮", en: "Give us this day our daily bread"),
        LiturgicalClause(latin: "Et dimitte nobis debita nostra", zhTw: "求祢寬恕我們的罪過", zhCn: "求你宽恕我们的罪过", en: "And forgive us our trespasses"),
        LiturgicalClause(latin: "Sed libera nos a malo", zhTw: "但救我們免於凶惡", zhCn: "但救我们免于凶恶", en: "But deliver us from evil"),
        LiturgicalClause(latin: "Te Deum laudamus, te Dominum confitemur", zhTw: "天主，我們讚美祢；上主，我們稱頌祢", zhCn: "天主，我们赞美你；上主，我们称颂你", en: "We praise you, O God, we acclaim you as Lord"),
        LiturgicalClause(latin: "Veni, Creator Spiritus", zhTw: "伏求聖神降臨", zhCn: "伏求圣神降临", en: "Come, Creator Spirit"),
        LiturgicalClause(latin: "Veni, Sancte Spiritus", zhTw: "聖神啊，請降臨", zhCn: "圣神啊，请降临", en: "Come, Holy Spirit"),
        LiturgicalClause(latin: "Emitte caelitus lucis tuae radium", zhTw: "從高天放射出祢智慧的光輝", zhCn: "从高天放射出你智慧的光辉", en: "Send forth from heaven the ray of your light"),
        LiturgicalClause(latin: "Ave verum corpus, natum de Maria Virgine", zhTw: "萬福，真實聖體，生於童貞瑪利亞", zhCn: "万福，真实圣体，生于童贞玛利亚", en: "Hail, true Body, born of the Virgin Mary"),
        LiturgicalClause(latin: "Vere passum, immolatum in cruce pro homine", zhTw: "曾為世人受難，奉獻於十字架上", zhCn: "曾为世人受难，奉献于十字架上", en: "Truly suffered, sacrificed on the cross for mankind"),
        LiturgicalClause(latin: "Panis angelicus fit panis hominum", zhTw: "天使之糧成為世人之糧", zhCn: "天使之粮成为世人之粮", en: "The bread of angels becomes the bread of mortals"),
        LiturgicalClause(latin: "Tantum ergo Sacramentum veneremur cernui", zhTw: "至聖聖事，我們俯首朝拜", zhCn: "至圣圣事，我们俯首朝拜", en: "Down in adoration falling, lo the sacred Host we hail"),
        LiturgicalClause(latin: "O salutaris Hostia, quae caeli pandis ostium", zhTw: "啊，救世的祭品，為我們開啟天國之門", zhCn: "啊，救世的祭品，为我们开启天国之门", en: "O saving Victim, opening wide the gate of heaven"),
        LiturgicalClause(latin: "Pange lingua gloriosi corporis mysterium", zhTw: "我舌歌詠光榮聖體之奧蹟", zhCn: "我舌歌咏光荣圣体之奥迹", en: "Sing, my tongue, the Savior's glory"),
        LiturgicalClause(latin: "Stabat Mater dolorosa", zhTw: "痛苦聖母站立在十字架旁", zhCn: "痛苦圣母站立在十字架旁", en: "At the cross her station keeping, stood the mournful Mother weeping"),
        LiturgicalClause(latin: "Adeste fideles, laeti triumphantes", zhTw: "齊來信眾，歡欣鼓舞", zhCn: "齐来信众，欢欣鼓舞", en: "O come, all ye faithful, joyful and triumphant"),
        LiturgicalClause(latin: "Venite, adoremus Dominum", zhTw: "齊來朝拜上主", zhCn: "齐来朝拜上主", en: "O come, let us adore the Lord"),
        LiturgicalClause(latin: "Ubi caritas et amor, Deus ibi est", zhTw: "仁愛與慈惠之所在，天主必在其中", zhCn: "仁爱与慈惠之所在，天主必在其中", en: "Where charity and love are, God is there"),
        LiturgicalClause(latin: "Laudate Dominum, omnes gentes", zhTw: "萬國萬民，請讚美上主", zhCn: "万国万民，请赞美上主", en: "Praise the Lord, all you nations"),
        LiturgicalClause(latin: "Magnificat anima mea Dominum", zhTw: "我的靈魂頌揚上主", zhCn: "我的灵魂颂扬上主", en: "My soul magnifies the Lord"),
        LiturgicalClause(latin: "Et exsultavit spiritus meus in Deo salutari meo", zhTw: "我的心神歡躍於天主，我的救主", zhCn: "我的心神欢跃于天主，我的救主", en: "And my spirit rejoices in God my Savior"),
        LiturgicalClause(latin: "Nunc dimittis servum tuum, Domine", zhTw: "主啊，現在可以照祢的話，放祢的僕人平安去了", zhCn: "主啊，现在可以照你的话，放你的仆人平安去了", en: "Lord, now you let your servant go in peace"),
        LiturgicalClause(latin: "Alleluia", zhTw: "阿肋路亞", zhCn: "阿肋路亚", en: "Alleluia"),
        LiturgicalClause(latin: "Amen", zhTw: "阿們", zhCn: "阿们", en: "Amen")
    ]

    private static let indexedClauses: [IndexedClause] = canonClauses.map { clause in
        let key = ecclesiasticalPhoneticKey(clause.latin)
        let bytes = Array(key.utf8)
        return IndexedClause(clause: clause, keyBytes: bytes, trigrams: buildTrigrams(bytes))
    }

    /// Converts Ecclesiastical Latin (or noisy Italian-phonetic ASR text) into a canonical
    /// ASCII phonetic skeleton for robust semi-global matching.
    public static func ecclesiasticalPhoneticKey(_ text: String) -> String {
        let decomposed = text.decomposedStringWithCompatibilityMapping
        var ascii: [Character] = []
        ascii.reserveCapacity(decomposed.count)
        for scalar in decomposed.unicodeScalars {
            if scalar.properties.generalCategory == .nonspacingMark { continue }
            let v = scalar.value
            if v >= 0x61 && v <= 0x7A {
                ascii.append(Character(scalar))
            } else if v >= 0x41 && v <= 0x5A {
                ascii.append(Character(UnicodeScalar(v + 32)!))
            }
        }
        guard !ascii.isEmpty else { return "" }
        var s = String(ascii)
        s = s.replacingOccurrences(of: "j", with: "i")
            .replacingOccurrences(of: "y", with: "i")
            .replacingOccurrences(of: "v", with: "u")
            .replacingOccurrences(of: "ph", with: "f")
            .replacingOccurrences(of: "th", with: "t")
            .replacingOccurrences(of: "ch", with: "k")
            .replacingOccurrences(of: "ae", with: "e")
            .replacingOccurrences(of: "oe", with: "e")
            .replacingOccurrences(of: "qu", with: "k")
            .replacingOccurrences(of: "x", with: "ks")
            .replacingOccurrences(of: "z", with: "ts")
            .replacingOccurrences(of: "ce", with: "Qe")
            .replacingOccurrences(of: "ci", with: "Qi")
            .replacingOccurrences(of: "c", with: "k")
            .replacingOccurrences(of: "h", with: "")
            .replacingOccurrences(of: "Q", with: "ch")

        var out: [UInt8] = []
        out.reserveCapacity(s.utf8.count)
        var prev: UInt8 = 0
        for b in s.utf8 {
            if b >= 0x61 && b <= 0x7A && b != prev {
                out.append(b)
                prev = b
            }
        }
        return String(decoding: out, as: UTF8.self)
    }

    private static func buildTrigrams(_ bytes: [UInt8]) -> Set<String> {
        guard bytes.count >= 3 else {
            return bytes.isEmpty ? [] : [String(decoding: bytes, as: UTF8.self)]
        }
        var set = Set<String>(minimumCapacity: bytes.count)
        for i in 0...(bytes.count - 3) {
            let tg = String(decoding: bytes[i..<(i + 3)], as: UTF8.self)
            set.insert(tg)
        }
        return set
    }

    /// Aligns ASR transcript against the Catholic liturgical canon using greedy non-overlapping
    /// semi-global Levenshtein span matching and a query-coverage guard.
    public static func align(_ rawText: String, chantMode: Bool) -> LiturgicalAlignmentResult? {
        let trimmed = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 4 else { return nil }

        var latinLetters = 0
        var nonLatinLetters = 0
        for scalar in trimmed.unicodeScalars {
            let v = scalar.value
            if v >= 0x0041 && v <= 0x024F {
                latinLetters += 1
            } else if v >= 0x0370 && CharacterSet.letters.contains(scalar) {
                nonLatinLetters += 1
            }
        }
        guard latinLetters >= 4 && nonLatinLetters * 2 <= latinLetters else { return nil }

        let qKey = ecclesiasticalPhoneticKey(trimmed)
        let qBytes = Array(qKey.utf8)
        guard qBytes.count >= 4 else { return nil }

        // Exact short interjection shortcut ("Amen", "Alleluia")
        if qBytes.count <= 9 {
            let minExactSim: Float = chantMode ? 0.78 : 0.92
            var bestShort: IndexedClause?
            var bestShortSim: Float = 0
            for ic in indexedClauses {
                if ic.keyBytes.count > 10 { continue }
                let d = fullLevenshtein(ic.keyBytes, qBytes)
                let sim = 1.0 - Float(d) / Float(max(ic.keyBytes.count, qBytes.count))
                if sim >= minExactSim && sim > bestShortSim {
                    bestShortSim = sim
                    bestShort = ic
                }
            }
            if let best = bestShort {
                return LiturgicalAlignmentResult(
                    canonicalLatin: best.clause.latin,
                    zhTw: best.clause.zhTw,
                    zhCn: best.clause.zhCn,
                    en: best.clause.en,
                    confidence: bestShortSim,
                    matchedClauseCount: 1
                )
            }
        }

        let minSim: Float = chantMode ? 0.72 : 0.88
        let minQueryCoverage: Float = 0.45
        let qTrigrams = buildTrigrams(qBytes)
        let maxClauseLen = Int(Float(qBytes.count) * 1.45) + 3

        var candidates: [SpanMatch] = []
        for ic in indexedClauses {
            let cLen = ic.keyBytes.count
            if cLen < 5 || cLen > maxClauseLen { continue }
            if cLen >= 6 && !qTrigrams.isEmpty && !ic.trigrams.isEmpty {
                var shared = false
                for tg in ic.trigrams where qTrigrams.contains(tg) {
                    shared = true
                    break
                }
                if !shared { continue }
            }
            let match = semiGlobalAlign(ic.keyBytes, qBytes)
            if match.sim >= minSim {
                candidates.append(SpanMatch(
                    indexed: ic,
                    spanStart: match.spanStart,
                    spanEnd: match.spanEnd,
                    sim: match.sim,
                    rankScore: match.sim * sqrt(Float(cLen))
                ))
            }
        }

        guard !candidates.isEmpty else { return nil }
        candidates.sort { $0.rankScore > $1.rankScore }

        var chosen: [SpanMatch] = []
        for cand in candidates {
            let candLen = max(1, cand.spanEnd - cand.spanStart)
            let overlaps = chosen.contains { existing in
                let exLen = max(1, existing.spanEnd - existing.spanStart)
                let interStart = max(cand.spanStart, existing.spanStart)
                let interEnd = min(cand.spanEnd, existing.spanEnd)
                let overlap = max(0, interEnd - interStart)
                return Float(overlap) >= 0.25 * Float(min(candLen, exLen))
            }
            if !overlaps {
                chosen.append(cand)
            }
        }
        guard !chosen.isEmpty else { return nil }
        chosen.sort { $0.spanStart < $1.spanStart }

        // Union coverage guard
        var coveredLen = 0
        var curStart = -1
        var curEnd = -1
        for m in chosen {
            if curStart == -1 {
                curStart = m.spanStart
                curEnd = m.spanEnd
            } else if m.spanStart <= curEnd {
                curEnd = max(curEnd, m.spanEnd)
            } else {
                coveredLen += (curEnd - curStart)
                curStart = m.spanStart
                curEnd = m.spanEnd
            }
        }
        if curStart != -1 { coveredLen += (curEnd - curStart) }

        let coverage = Float(coveredLen) / Float(qBytes.count)
        let shortSingleExact = chosen.count == 1 && qBytes.count <= 16 && chosen[0].sim >= 0.85
        guard coverage >= minQueryCoverage || shortSingleExact else { return nil }

        let avgConf = min(1.0, max(0.0, chosen.reduce(0) { $0 + $1.sim } / Float(chosen.count)))
        return LiturgicalAlignmentResult(
            canonicalLatin: chosen.map(\.indexed.clause.latin).joined(separator: ", "),
            zhTw: chosen.map(\.indexed.clause.zhTw).joined(separator: "，"),
            zhCn: chosen.map(\.indexed.clause.zhCn).joined(separator: "，"),
            en: chosen.map(\.indexed.clause.en).joined(separator: ", "),
            confidence: avgConf,
            matchedClauseCount: chosen.count
        )
    }

    public static func translateForTarget(_ result: LiturgicalAlignmentResult, targetCode: String) -> String? {
        switch targetCode.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
        case "zh-tw", "zh-hant", "zh":
            return result.zhTw
        case "zh-cn", "zh-hans":
            return result.zhCn
        case "en":
            return result.en
        case "la":
            return result.canonicalLatin
        default:
            return nil
        }
    }

    private static func semiGlobalAlign(_ pattern: [UInt8], _ query: [UInt8]) -> LocalSpan {
        let m = pattern.count
        let n = query.count
        var prevCost = [Int](repeating: 0, count: n + 1)
        var curCost = [Int](repeating: 0, count: n + 1)
        var prevStart = Array(0...n)
        var curStart = [Int](repeating: 0, count: n + 1)

        for i in 1...m {
            let pByte = pattern[i - 1]
            curCost[0] = i
            curStart[0] = 0
            for j in 1...n {
                let sub = pByte == query[j - 1] ? 0 : 1
                let diagCost = prevCost[j - 1] + sub
                let upCost = prevCost[j] + 1
                let leftCost = curCost[j - 1] + 1
                if diagCost <= upCost && diagCost <= leftCost {
                    curCost[j] = diagCost
                    curStart[j] = prevStart[j - 1]
                } else if upCost <= leftCost {
                    curCost[j] = upCost
                    curStart[j] = prevStart[j]
                } else {
                    curCost[j] = leftCost
                    curStart[j] = curStart[j - 1]
                }
            }
            swap(&prevCost, &curCost)
            swap(&prevStart, &curStart)
        }

        var bestDist = Int.max
        var bestEnd = 0
        var bestStart = 0
        for j in 1...n {
            let d = prevCost[j]
            if d < bestDist {
                bestDist = d
                bestEnd = j
                bestStart = prevStart[j]
            }
        }
        let spanLen = max(1, bestEnd - bestStart)
        let sim = min(1.0, max(0.0, 1.0 - Float(bestDist) / Float(max(m, spanLen))))
        return LocalSpan(spanStart: bestStart, spanEnd: bestEnd, sim: sim)
    }

    private static func fullLevenshtein(_ a: [UInt8], _ b: [UInt8]) -> Int {
        let m = a.count
        let n = b.count
        var prev = Array(0...n)
        var cur = [Int](repeating: 0, count: n + 1)
        for i in 1...m {
            cur[0] = i
            let ca = a[i - 1]
            for j in 1...n {
                let cost = ca == b[j - 1] ? 0 : 1
                cur[j] = min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            swap(&prev, &cur)
        }
        return prev[n]
    }
}
