// test_system_fonts.cpp: which of a device's own font files can draw Arabic (Lib/SystemFontNames.h).
// The game asks for Arial, a phone has Roboto, and Roboto has no Arabic: the letters come from the
// device's Arabic face, and the start-up scan and the glyph fallback both have to recognise its file.

#include "test_harness.h"

#include "Lib/SystemFontNames.h"

TEST(system_fonts_recognise_the_device_arabic_faces_by_name)
{
        // every Android that ships Arabic: the Naskh cut up to 11, the Sans cut and its UI face since
        // 12, Droid Naskh before that, and a vendor's own name
        CHECK( SystemFontNames::canDrawArabic( "NotoNaskhArabic-Regular.ttf" ) );
        CHECK( SystemFontNames::canDrawArabic( "/system/fonts/NotoNaskhArabic-Regular.ttf" ) );
        CHECK( SystemFontNames::canDrawArabic( "NotoSansArabic-Regular.ttf" ) );
        CHECK( SystemFontNames::canDrawArabic( "/system/fonts/NotoSansArabicUI-Regular.ttf" ) );
        CHECK( SystemFontNames::canDrawArabic( "DroidNaskh-Regular.ttf" ) );
        CHECK( SystemFontNames::canDrawArabic( "SamsungArabic-Regular.ttf" ) );
        CHECK( SystemFontNames::canDrawArabic( "notosansarabic-bold.ttf" ) );
        // the faces the game falls back to for Latin, CJK and symbols carry no Arabic
        CHECK( !SystemFontNames::canDrawArabic( "Roboto-Regular.ttf" ) );
        CHECK( !SystemFontNames::canDrawArabic( "RobotoCondensed-Bold.ttf" ) );
        CHECK( !SystemFontNames::canDrawArabic( "DroidSansFallback.ttf" ) );
        CHECK( !SystemFontNames::canDrawArabic( "NotoSansCJK-Regular.ttc" ) );
        CHECK( !SystemFontNames::canDrawArabic( "NotoSansSymbols-Regular.ttf" ) );
        CHECK( !SystemFontNames::canDrawArabic( "" ) );
        CHECK( !SystemFontNames::canDrawArabic( NULL ) );
}
