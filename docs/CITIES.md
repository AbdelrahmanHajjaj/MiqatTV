# Cities

The catalog has **137 cities in 43 countries**, grouped into six regions. Android TV
and LG choose a location from it in Prayer times settings; the phone can also use
device location (see [phone](PHONE.md)).

The source is [`shared/data/cities.json`](../shared/data/cities.json), with
country grouping in [`regions.json`](../shared/data/regions.json); see
[data](DATA.md) for generation. Keep existing IDs and order. Update the totals and
table here when the catalog changes.

Each city carries a default calculation method and Asr school. These are editable
defaults, not verified mosque timetables. Choosing a different city resets the
method and Asr school to that city's defaults; per-prayer offsets are kept, so
review them after changing location. See [prayer methods](PRAYER-METHODS.md).

## Included locations

| Country / الدولة | Cities / المدن |
|---|---|
| Egypt / مصر | Cairo / القاهرة; Giza / الجيزة; Alexandria / الإسكندرية; Mansoura / المنصورة; Tanta / طنطا; Port Said / بورسعيد; Suez / السويس; Asyut / أسيوط; Luxor / الأقصر; Aswan / أسوان |
| Saudi Arabia / السعودية | Makkah / مكة المكرمة; Madinah / المدينة المنورة; Riyadh / الرياض; Jeddah / جدة; Dammam / الدمام; Taif / الطائف; Tabuk / تبوك; Abha / أبها |
| UAE / الإمارات | Dubai / دبي; Abu Dhabi / أبو ظبي; Sharjah / الشارقة; Al Ain / العين |
| Kuwait / الكويت | Kuwait City / الكويت |
| Qatar / قطر | Doha / الدوحة |
| Jordan / الأردن | Amman / عمّان; Irbid / إربد; Zarqa / الزرقاء; Aqaba / العقبة |
| Palestine / فلسطين | Jerusalem / القدس; Ramallah / رام الله; Nablus / نابلس; Hebron / الخليل; Bethlehem / بيت لحم; Jenin / جنين; Tulkarm / طولكرم; Qalqilya / قلقيلية; Salfit / سلفيت; Tubas / طوباس; Jericho / أريحا; Gaza / غزة; Jabalia / جباليا; Deir al-Balah / دير البلح; Khan Yunis / خان يونس; Rafah / رفح |
| Lebanon / لبنان | Beirut / بيروت; Tripoli / طرابلس; Sidon / صيدا; Tyre / صور; Baalbek / بعلبك |
| Syria / سوريا | Damascus / دمشق; Aleppo / حلب; Homs / حمص; Hama / حماة; Latakia / اللاذقية; Deir ez-Zor / دير الزور |
| Iraq / العراق | Baghdad / بغداد; Basra / البصرة; Mosul / الموصل; Erbil / أربيل; Najaf / النجف; Karbala / كربلاء; Kirkuk / كركوك; Sulaymaniyah / السليمانية |
| Bahrain / البحرين | Manama / المنامة; Muharraq / المحرق |
| Oman / عُمان | Muscat / مسقط; Salalah / صلالة; Sohar / صحار; Nizwa / نزوى |
| Yemen / اليمن | Sanaa / صنعاء; Aden / عدن; Taiz / تعز; Hodeidah / الحديدة; Mukalla / المكلا |
| United States / الولايات المتحدة | New York / نيويورك; Chicago / شيكاغو; Dallas / دالاس; Houston / هيوستن; Los Angeles / لوس أنجلوس |
| Canada / كندا | Toronto / تورونتو |
| India / الهند | Bengaluru / بنغالور; Kozhikode / كوزيكود; Mumbai / مومباي; Delhi / دلهي; Hyderabad / حيدر أباد; Chennai / تشيناي; Kolkata / كولكاتا; Ahmedabad / أحمد أباد; Pune / بونه; Lucknow / لكهنؤ; Srinagar / سرينغار; Kochi / كوتشي; Malappuram / ملابورام; Bhopal / بوبال; Patna / باتنا |
| Pakistan / باكستان | Karachi / كراتشي; Lahore / لاهور; Islamabad / إسلام أباد; Rawalpindi / راولبندي; Peshawar / بيشاور |
| Bangladesh / بنغلاديش | Dhaka / دكا; Chittagong / شيتاغونغ |
| Sri Lanka / سريلانكا | Colombo / كولمبو |
| Maldives / المالديف | Malé / ماليه |
| Indonesia / إندونيسيا | Jakarta / جاكرتا; Surabaya / سورابايا; Bandung / باندونغ; Medan / ميدان |
| Malaysia / ماليزيا | Kuala Lumpur / كوالالمبور; Penang / بينانغ |
| Singapore / سنغافورة | Singapore / سنغافورة |
| Brunei / بروناي | Bandar Seri Begawan / بندر سري بكاوان |
| Thailand / تايلاند | Bangkok / بانكوك |
| Japan / اليابان | Tokyo / طوكيو |
| South Korea / كوريا الجنوبية | Seoul / سيول |
| Turkey / تركيا | Istanbul / إسطنبول; Ankara / أنقرة |
| United Kingdom / المملكة المتحدة | London / لندن; Birmingham / برمنغهام; Manchester / مانشستر; Leamington Spa / ليمينغتون سبا |
| France / فرنسا | Paris / باريس |
| Germany / ألمانيا | Berlin / برلين; Frankfurt / فرانكفورت |
| Netherlands / هولندا | Amsterdam / أمستردام |
| Belgium / بلجيكا | Brussels / بروكسل |
| Austria / النمسا | Vienna / فيينا |
| Switzerland / سويسرا | Zurich / زيورخ |
| Italy / إيطاليا | Rome / روما |
| Spain / إسبانيا | Madrid / مدريد |
| Bosnia and Herzegovina / البوسنة والهرسك | Sarajevo / سراييفو |
| Kenya / كينيا | Nairobi / نيروبي |
| Nigeria / نيجيريا | Lagos / لاغوس |
| South Africa / جنوب أفريقيا | Johannesburg / جوهانسبرغ |
| Australia / أستراليا | Sydney / سيدني; Melbourne / ملبورن |
| New Zealand / نيوزيلندا | Auckland / أوكلاند |
