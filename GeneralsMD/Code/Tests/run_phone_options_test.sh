#!/usr/bin/env bash
#       Copyright 2026 İlyas Akın
#       Additional terms under GNU GPL section 7 apply: see LICENSE.md.
#
#       This program is free software: you can redistribute it and/or modify
#       it under the terms of the GNU General Public License as published by
#       the Free Software Foundation, either version 3 of the License, or
#       (at your option) any later version.
#
#       This program is distributed in the hope that it will be useful,
#       but WITHOUT ANY WARRANTY; without even the implied warranty of
#       MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
#       GNU General Public License for more details.
#
#       You should have received a copy of the GNU General Public License
#       along with this program.  If not, see <http://www.gnu.org/licenses/>.
# The phone's option ceilings, run against the real catalogue instead of read off it.
#
# run_frame_limit_test.sh greps the sources for the shape of the rule; this compiles the rule's own
# translation units (Common/OptionsCatalog.cpp and Common/GlobalData.cpp, unmodified) into a host
# binary and drives it.  That matters because the two things the ceilings get wrong are not visible in
# a diff: an entry count that offers a level the player's box has no row for, and a value that reaches
# memory past the ceiling through a door nobody thought of (a stored Options.ini, a preset, the menu's
# own widgets).  The catalogue is the one place all those doors pass through, so it is what runs here:
#
#   1. the picture box - a desktop's eight rows ending at 60, a phone's five ending at 30, and every
#      entry of both mapping back onto itself;
#   2. the clamp - a desktop keeps 16x and a High shadow map, a phone reads them as 4x and Medium, and
#      a stored "Anisotropy 0" (the card's own choice, 16x on a recent one) reads as 4x as well;
#   3. the profile itself - forcePhoneOptionsFor( TRUE ) holds every ceiling with -touch off, and
#      forcePhoneOptions() answers to the run: this is the app, which never passes -touch;
#   4. a desktop's run moves nothing at all;
#   5. Ultra, the fork's picture - a phone at High holds the looks, the smoothing and the Modern water
#      off, at Ultra it draws the quality table's own column there, its ceilings still hold, and a
#      Classic run leaves all of it off at every step.  Every row the phone greys is named by a control
#      the table knows, so none of them can surface on the page where a tap would set it.  The menu's
#      own half - both doors to the step unticking the Classic box - is a source check at the end,
#      because OptionsMenu.cpp needs the whole shell to compile.
#
# What it does not prove: the menu's own widgets (OptionsMenu.cpp needs the whole shell and GameSpy to
# link), and anything about a device - no GPU here.  The menu's side is clampOptionValue's, which is
# checked, plus the three source checks run_frame_limit_test.sh keeps.  The file itself is parsed on
# its own below, with the four headers the build generates or vendors stubbed: that catches a syntax
# or declaration error, not a link error and not how the screen looks.
#
# The ceilings are phoneMaxShadowQuality() and its siblings, which ask CpuClusters_isWeakPhone(), so
# Common/System/CpuClusters.cpp is compiled here rather than stubbed: it builds on a host as-is (its
# Android-only code is behind __ANDROID__) and answers "not weak" there, which is what a desktop has,
# so the tiers below are the phone's.  A weak phone's own arithmetic is Tests/test_gameengine.cpp's.
set -u

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
CODE="$ROOT/GeneralsMD/Code"

CXX=${CXX:-c++}
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT

# BuildFingerprint.h is CMake's, and GlobalData's CRC of the executable reads it
mkdir -p "$OUT/include/gamespy/ghttp"
cat > "$OUT/include/BuildFingerprint.h" <<'EOF'
#define BUILD_FINGERPRINT "host"
#define BUILD_BRANCH "host"
#define BUILD_COMMIT "host"
#define BUILD_DATE "host"
EOF
# GlobalData.cpp names ghttp through GameNetwork/GameSpy; nothing here calls it.  peer.h and gp.h are
# here for the parse check below, which reaches them through GameNetwork/GameSpy/PeerDefs.h.
cat > "$OUT/include/gamespy/ghttp/ghttp.h" <<'EOF'
#ifndef STUB_GHTTP_H
#define STUB_GHTTP_H
extern void ghttpSetProxy( const char *proxy );
#endif
EOF
mkdir -p "$OUT/include/gamespy/peer" "$OUT/include/gamespy/gp"
cat > "$OUT/include/gamespy/peer/peer.h" <<'EOF'
#ifndef STUB_PEER_H
#define STUB_PEER_H
typedef struct SPeer PEER;
#endif
EOF
cat > "$OUT/include/gamespy/gp/gp.h" <<'EOF'
#ifndef STUB_GP_H
#define STUB_GP_H
typedef int GPEnum;
typedef int GPProfile;
#endif
EOF

cat > "$OUT/stubs.cpp" <<'EOF'
#include "Common/UserPreferences.h"
#include "Common/FileSystem.h"
#include "Common/ArchiveFileSystem.h"
#include "Common/GameAudio.h"
#include "GameClient/Mouse.h"
#include "GameClient/View.h"

// the singletons GlobalData's constructor and destructor name; none of them is reached for an option
FileSystem *TheFileSystem = NULL;
ArchiveFileSystem *TheArchiveFileSystem = NULL;
AudioManager *TheAudio = NULL;
Mouse *TheMouse = NULL;
View *TheTacticalView = NULL;

// Common/UserPreferences.cpp's four one-liners, copied verbatim: that file pulls the whole shell and
// GameSpy in, and loadOptionsFromPreferences only needs these
UserPreferences::UserPreferences( void ) { }
UserPreferences::~UserPreferences( void ) { }

AsciiString UserPreferences::getAsciiString(AsciiString key, AsciiString defaultValue) const
{
	UserPreferences::const_iterator it = find(key);
	if (it == end())
		return defaultValue;
	return it->second;
}

Bool UserPreferences::getBool(AsciiString key, Bool defaultValue) const
{
	AsciiString val = getAsciiString(key, AsciiString::TheEmptyString);
	if (val.isEmpty())
		return defaultValue;
	val.toLower();
	return (val == "1" || val == "t" || val == "true" || val == "y" || val == "yes" || val == "ok");
}

Int UserPreferences::getInt(AsciiString key, Int defaultValue) const
{
	AsciiString val = getAsciiString(key, AsciiString::TheEmptyString);
	if (val.isEmpty())
		return defaultValue;
	return atoi(val.str());
}

#define STUBBED_CALL(what) do { \
	printf( "FAIL: the harness reached %s, which it stubs on the understanding that it never runs\n", (what) ); \
	exit( 2 ); } while( 0 )

Bool UserPreferences::load(AsciiString) { STUBBED_CALL( "UserPreferences::load" ); return FALSE; }
Bool UserPreferences::write( void ) { STUBBED_CALL( "UserPreferences::write" ); return FALSE; }

// GlobalData's constructor ends in computeExeCRC, which asks the file system for the MP scripts.  With no
// install behind them these answer "no such file" the way an empty one would, which leaves the CRC a
// fingerprint of nothing - and no option checked here depends on it.
File *FileSystem::openFile( const Char *, Int ) { return NULL; }
Bool FileSystem::doesFileExist( const Char * ) const { return FALSE; }
AsciiString FileSystem::modLooseFile( const AsciiString &, Bool * ) const { return AsciiString::TheEmptyString; }
void FileSystem::setFocus( Int ) { }

// OptionsCatalog's preset line asks this for an Options.ini naming StaticGameLOD and no GraphicsQuality;
// the harness boots with neither, so the answer only has to be a level the catalogue refuses.
#include "Common/GameLOD.h"
Int GameLODManager::getStaticGameLODIndex( AsciiString ) { return STATIC_GAME_LOD_UNKNOWN; }

#include "Common/CriticalSection.h"
#include "Common/JobSystem.h"
#include "Common/Debug.h"
#include "Common/UnicodeString.h"
#include <stdio.h>
CriticalSection *TheMemoryPoolCriticalSection = NULL;   // ScopedCriticalSection skips a null one
CriticalSection *TheDmaCriticalSection = NULL;
DEBUG_EXTERN_C void ReleaseCrash( const char *reason ) { STUBBED_CALL( reason ? reason : "ReleaseCrash" ); }
Bool JobSystem::isWorkerThread( void ) { return FALSE; }
void JobSystem::noteWorkerAllocation( void ) { }
void UnicodeString::releaseBuffer() { STUBBED_CALL( "UnicodeString::releaseBuffer" ); }
FILE *zh_fopen( const char *path, const char *mode ) { return fopen( path, mode ); }
EOF

cat > "$OUT/phone_options.cpp" <<'EOF'
#include "PreRTS.h"
#include "Common/OptionsCatalog.h"
#include "Common/GameLOD.h"
#include "Common/CpuClusters.h"
#include "Common/GlobalData.h"
#include "Common/UserPreferences.h"
#include <stdio.h>

static int failures = 0;
#define CHECK(expr) do { if(!(expr)) { printf("FAIL %s:%d %s\n", __FILE__, __LINE__, #expr); ++failures; } } while(0)
#define CHECK_EQ(a,b) do { if(!((a)==(b))) { printf("FAIL %s:%d %s == %s (%d vs %d)\n", __FILE__, __LINE__, #a, #b, (int)(a), (int)(b)); ++failures; } } while(0)

static GlobalData *savedData;
static void boot(void) { savedData = TheWritableGlobalData; TheWritableGlobalData = NEW GlobalData; }
static void shutdown(void) { delete TheWritableGlobalData; TheWritableGlobalData = savedData; }

int main(void)
{
	// 1. the box sizes: a desktop's box has no 30 row, a phone's is 144, 120, 90, 60 and 30
	boot();
	const OptionDef *rate = findOptionDef( "FrameRateLimit" );
	CHECK( rate != NULL );
	TheWritableGlobalData->m_touchControls = FALSE;
	CHECK_EQ( optionEntryCount( *rate ), 8 );
	// the row past the box's last is no entry, and reads as Off rather than as a rate nobody picked
	CHECK_EQ( optionValueForEntry( *rate, optionEntryCount( *rate ) ), 0 );
	CHECK_EQ( frameRateLimitForLevel( optionValueForEntry( *rate, optionEntryCount( *rate ) - 1 ) ), 60 );
	TheWritableGlobalData->m_touchControls = TRUE;
	CHECK_EQ( optionEntryCount( *rate ), 5 );
	CHECK_EQ( frameRateLimitForLevel( optionValueForEntry( *rate, 0 ) ), 144 );
	CHECK_EQ( frameRateLimitForLevel( optionValueForEntry( *rate, 1 ) ), 120 );
	CHECK_EQ( frameRateLimitForLevel( optionValueForEntry( *rate, 2 ) ), 90 );
	CHECK_EQ( frameRateLimitForLevel( optionValueForEntry( *rate, 3 ) ), 60 );
	CHECK_EQ( frameRateLimitForLevel( optionValueForEntry( *rate, 4 ) ), 30 );
	CHECK_EQ( optionValueForEntry( *rate, 5 ), 0 );
	// a rate the phone's box has no row for is the fastest row it keeps, and 30 is a phone's alone
	CHECK_EQ( clampOptionValue( *rate, 1 ), (Int)FRAME_RATE_LIMIT_60 );
	CHECK_EQ( clampOptionValue( *rate, 5 ), (Int)FRAME_RATE_LIMIT_60 );
	CHECK_EQ( clampOptionValue( *rate, FRAME_RATE_LIMIT_90 ), (Int)FRAME_RATE_LIMIT_90 );
	CHECK_EQ( clampOptionValue( *rate, FRAME_RATE_LIMIT_30 ), (Int)FRAME_RATE_LIMIT_30 );
	CHECK_EQ( clampOptionValue( *rate, 2 ), 2 );
	TheWritableGlobalData->m_touchControls = FALSE;
	CHECK_EQ( clampOptionValue( *rate, FRAME_RATE_LIMIT_30 ), (Int)FRAME_RATE_LIMIT_60 );
	CHECK_EQ( clampOptionValue( *rate, FRAME_RATE_LIMIT_90 ), (Int)FRAME_RATE_LIMIT_90 );
	shutdown();

	// 2. the clamp at every door: the menu's widgets, a stored file, a preset all come through here
	boot();
	const OptionDef *shadow = findOptionDef( "ShadowQuality" );
	const OptionDef *aniso = findOptionDef( "Anisotropy" );
	CHECK( shadow != NULL );
	CHECK( aniso != NULL );
	TheWritableGlobalData->m_touchControls = FALSE;
	CHECK_EQ( clampOptionValue( *shadow, 3 ), 3 );
	CHECK_EQ( clampOptionValue( *aniso, 16 ), 16 );
	CHECK_EQ( clampOptionValue( *aniso, 0 ), 0 );
	TheWritableGlobalData->m_touchControls = TRUE;
	CHECK_EQ( clampOptionValue( *shadow, 3 ), (Int)PHONE_MAX_SHADOW_QUALITY );
	CHECK_EQ( clampOptionValue( *shadow, 1 ), 1 );
	CHECK_EQ( clampOptionValue( *shadow, 0 ), 0 );
	CHECK_EQ( clampOptionValue( *aniso, 16 ), (Int)PHONE_MAX_ANISOTROPY );
	CHECK_EQ( clampOptionValue( *aniso, 0 ), (Int)PHONE_MAX_ANISOTROPY );
	CHECK_EQ( clampOptionValue( *aniso, 2 ), 2 );

	// the ceilings ask the device (CpuClusters_isWeakPhone); a host is never a weak phone, and
	// whichever tier answers must sit at or under the phone's, never above it
	CHECK( !CpuClusters_isWeakPhone() );
	CHECK_EQ( phoneMaxShadowQuality(), (Int)PHONE_MAX_SHADOW_QUALITY );
	CHECK_EQ( phoneMaxAnisotropy(), (Int)PHONE_MAX_ANISOTROPY );
	CHECK_EQ( phoneMaxParticleCount(), (Int)PHONE_MAX_PARTICLE_COUNT );
	CHECK_EQ( phoneTextureFilteringEntryCount(), (Int)PHONE_TEXTURE_FILTERING_ENTRY_COUNT );
	CHECK( WEAK_PHONE_MAX_SHADOW_QUALITY <= PHONE_MAX_SHADOW_QUALITY );
	CHECK( WEAK_PHONE_MAX_ANISOTROPY <= PHONE_MAX_ANISOTROPY );
	CHECK( WEAK_PHONE_MAX_PARTICLE_COUNT <= PHONE_MAX_PARTICLE_COUNT );
	CHECK( WEAK_PHONE_TEXTURE_FILTERING_ENTRY_COUNT <= PHONE_TEXTURE_FILTERING_ENTRY_COUNT );

	UserPreferences pref;
	pref[ AsciiString( "ShadowQuality" ) ] = AsciiString( "3" );
	pref[ AsciiString( "Anisotropy" ) ] = AsciiString( "16" );
	loadOptionsFromPreferences( pref );
	CHECK_EQ( TheGlobalData->m_shadowQuality, (Int)PHONE_MAX_SHADOW_QUALITY );
	CHECK_EQ( TheGlobalData->m_anisotropyLevel, (Int)PHONE_MAX_ANISOTROPY );
	shutdown();

	// 3. the profile on the app's run: an Android build that never passes -touch
	boot();
	GlobalData *data = TheWritableGlobalData;
	data->m_touchControls = FALSE;
	data->m_shadowQuality = 3;
	data->m_anisotropyLevel = 16;
	data->m_maxParticleCount = 5000;
	data->m_particleCapOverride = 5000;
	data->m_gpuParticleCapacity = 1 << 20;
	data->m_gpuParticleCapacityOverride = 1 << 20;
	data->m_useHeatEffects = TRUE;
	data->m_frameRateLimit = 1;

	// a desktop's run moves nothing
	forcePhoneOptionsFor( FALSE );
	CHECK_EQ( data->m_shadowQuality, 3 );
	CHECK_EQ( data->m_anisotropyLevel, 16 );
	CHECK_EQ( data->m_maxParticleCount, 5000 );
	CHECK_EQ( data->m_frameRateLimit, 1 );
	CHECK( data->m_useHeatEffects );

	forcePhoneOptionsFor( TRUE );
	CHECK_EQ( data->m_shadowQuality, (Int)PHONE_MAX_SHADOW_QUALITY );
	CHECK_EQ( data->m_anisotropyLevel, (Int)PHONE_MAX_ANISOTROPY );
	CHECK_EQ( data->m_maxParticleCount, (Int)PHONE_MAX_PARTICLE_COUNT );
	CHECK_EQ( data->m_particleCapOverride, (Int)PHONE_MAX_PARTICLE_COUNT );
	CHECK_EQ( data->m_gpuParticleCapacity, (Int)PHONE_GPU_PARTICLE_CAPACITY );
	CHECK_EQ( data->m_gpuParticleCapacityOverride, (Int)PHONE_GPU_PARTICLE_CAPACITY );
	CHECK( !data->m_useHeatEffects );
	CHECK_EQ( data->m_frameRateLimit, (Int)FRAME_RATE_LIMIT_60 );
	data->m_anisotropyLevel = 2;
	forcePhoneOptionsFor( TRUE );
	CHECK_EQ( data->m_anisotropyLevel, 2 );

	// forcePhoneOptions is forcePhoneOptionsFor( phoneOptionsThisRun() )
	data->m_shadowQuality = 2;
	forcePhoneOptions();
	CHECK_EQ( data->m_shadowQuality, 2 );
	data->m_touchControls = TRUE;
	forcePhoneOptions();
	CHECK_EQ( data->m_shadowQuality, (Int)PHONE_MAX_SHADOW_QUALITY );
	shutdown();

	// 4. Ultra is the Reforged picture: the rows the phone's page greys take the quality table's column
	//    there instead of being held off, so the slider's top step means on the app what it means on a
	//    desktop.  Below it they stay off, and a Classic run keeps them off at every step.
	boot();
	data = TheWritableGlobalData;
	data->m_touchControls = TRUE;
	data->m_classicGraphics = FALSE;
	const OptionDef *ao = findOptionDef( "AmbientOcclusion" );
	const OptionDef *msaa = findOptionDef( "MSAA" );
	const OptionDef *water = findOptionDef( "ReforgedWater" );
	const OptionDef *bloom = findOptionDef( "Bloom" );
	const Int ultra = TheGraphicsQualityAnchors[ STATIC_GAME_LOD_ULTRA ];
	CHECK( ao && msaa && water && bloom );
	CHECK( optionHiddenOnPhone( *ao ) );
	CHECK( optionHiddenOnPhone( *water ) );

	// High: the page greys them and memory holds them off
	data->m_graphicsQuality = TheGraphicsQualityAnchors[ STATIC_GAME_LOD_HIGH ];
	ao->set( 1 );
	msaa->set( 3 );
	water->set( 1 );
	bloom->set( 4 );
	forcePhoneOptionsFor( TRUE );
	CHECK_EQ( ao->get(), 0 );
	CHECK_EQ( msaa->get(), 0 );
	CHECK_EQ( water->get(), 0 );
	CHECK_EQ( bloom->get(), 0 );

	// Ultra: the table's own column there - 8x multisampling, the Modern surface, the looks above High
	data->m_graphicsQuality = ultra;
	forcePhoneOptionsFor( TRUE );
	CHECK_EQ( ao->get(), findGraphicsQualityRow( "CheckAmbientOcclusion" )->values[ ultra ] );
	CHECK_EQ( msaa->get(), findGraphicsQualityRow( "ComboBoxMSAA" )->values[ ultra ] );
	CHECK_EQ( water->get(), (Int)WATER_STYLE_COUNT - 1 );
	CHECK_EQ( bloom->get(), findGraphicsQualityRow( "ComboBoxBloom" )->values[ ultra ] );
	CHECK( ao->get() != 0 && msaa->get() != 0 && water->get() != 0 && bloom->get() != 0 );

	// the ceilings are still the phone's: the picture is what Ultra buys, not the particle ring
	data->m_shadowQuality = 3;
	data->m_anisotropyLevel = 16;
	data->m_maxParticleCount = 1000000;
	forcePhoneOptionsFor( TRUE );
	CHECK_EQ( data->m_shadowQuality, (Int)PHONE_MAX_SHADOW_QUALITY );
	CHECK_EQ( data->m_anisotropyLevel, (Int)PHONE_MAX_ANISOTROPY );
	CHECK_EQ( data->m_maxParticleCount, (Int)PHONE_MAX_PARTICLE_COUNT );

	// a Classic run draws none of it: its art is not the picture these rows make up
	data->m_classicGraphics = TRUE;
	forcePhoneOptionsFor( TRUE );
	CHECK_EQ( ao->get(), 0 );
	CHECK_EQ( msaa->get(), 0 );
	CHECK_EQ( water->get(), 0 );
	CHECK_EQ( bloom->get(), 0 );

	// the picture's controls name table rows: a name the table does not know would leave its row on the
	// phone's page, where a tap could set what the clamp is about to take away
	static const char *const pictureKeys[] = { "AmbientOcclusion", "SunShafts", "InternalHdr", "Firelight",
		"HeatHaze", "SmokeFireLighting", "VolumetricSmokeShadows", "ShadowsForParticles", "TerrainRelief",
		"FractalTrees",
		"Weather", "Atmosphere", "MapLight", "ReforgedWater", "CloudStyle", "MSAA", "FullDetailAtDistance",
		"ParticleBounce", "Bloom" };
	for( Int i = 0; i < (Int)( sizeof( pictureKeys ) / sizeof( pictureKeys[ 0 ] ) ); ++i )
	{
		const OptionDef *def = findOptionDef( pictureKeys[ i ] );
		CHECK( def != NULL );
		if( def != NULL )
			CHECK( optionHiddenOnPhone( *def ) );
	}
	shutdown();

	printf( failures ? "FAILURES: %d\n" : "phone option checks passed\n", failures );
	return failures ? 1 : 0;
}
EOF

INC=(-I"$OUT/include" -I"$CODE/GameEngine/Include" -I"$CODE/GameEngine/Include/Precompiled"
	-I"$CODE/GameEngineDevice/Include" -I"$CODE/Libraries/Include"
	-I"$CODE/Libraries/Include/Platform/PosixD3D9" -I"$CODE/Libraries/Source/WWVegas"
	-I"$CODE/Libraries/Source/WWVegas/WW3D2" -I"$CODE/Libraries/Source/WWVegas/WWLib"
	-I"$CODE/Libraries/Source/WWVegas/WWMath" -I"$CODE/Libraries/Source/WWVegas/WWDebug"
	-I"$CODE/Libraries/Source/WWVegas/WWSaveLoad" -I"$CODE/Libraries/Source/WWVegas/Wwutil"
	-Wno-unknown-pragmas)

# ZH_BUILD_FINGERPRINT is CMake's too, numeric: GlobalData computes the CRC over UnsignedInt
# ZH_EAGER_VTABLE_STUB_NO_POOL keeps the eager vtable stubs off the memory pool, which needs a device
"$CXX" -std=c++17 -O1 -ffunction-sections -fdata-sections -Wl,--gc-sections \
	-DZH_BUILD_FINGERPRINT=0x12345678 -DZH_EAGER_VTABLE_STUB_NO_POOL "${INC[@]}" \
	"$OUT/phone_options.cpp" "$OUT/stubs.cpp" \
	"$CODE/Tests/gcc_eager_vtable_stubs.cpp" \
	"$CODE/GameEngine/Source/Common/OptionsCatalog.cpp" \
	"$CODE/GameEngine/Source/Common/System/CpuClusters.cpp" \
	"$CODE/GameEngine/Source/Common/GlobalData.cpp" \
	"$CODE/GameEngine/Source/Common/System/AsciiString.cpp" \
	"$CODE/GameEngine/Source/Common/System/Snapshot.cpp" \
	"$CODE/GameEngine/Source/Common/System/SubsystemInterface.cpp" \
	"$CODE/GameEngine/Source/Common/RTS/Money.cpp" \
	"$CODE/GameEngine/Source/Common/version.cpp" \
	"$CODE/GameEngine/Source/Common/System/GameMemory.cpp" \
	"$CODE/GameEngine/Source/Common/System/MemoryInit.cpp" \
	"$CODE/GameEngine/Source/Common/System/ExecutableDirectory.cpp" \
	-o "$OUT/phone_options" || {
	echo "the catalogue did not build on this host (it needs g++ and the headers only)" >&2
	exit 2
}
"$OUT/phone_options" || exit 1

# The menu's half of the same rule, which cannot run here (OptionsMenu.cpp needs the whole shell): both
# doors to the step untick the Classic box, so the rows Ultra draws are the rows the page shows.
MENU="$CODE/GameEngine/Source/GameClient/GUI/GUICallbacks/Menus/OptionsMenu.cpp"
menuFail=0

# The file parses, with the definitions gameengine is compiled with (CMakeLists.txt) and the headers the
# build generates or vendors stubbed: a screen drawn by code is otherwise only checked by greps, and a
# grep passes a file that no longer compiles.
"$CXX" -std=c++17 -fsyntax-only -DZH_PLATFORM_POSIX -DIG_DEBUG_STACKTRACE -DZ_PREFIX -D_RELEASE \
	"${INC[@]}" "$MENU" 2>"$OUT/menu.txt" || {
	echo "FAIL: the options menu no longer parses:" >&2
	grep "error" "$OUT/menu.txt" | head -5 >&2
	exit 1
}
echo "OK the options menu parses on its own"
wantMenu() {  # wantMenu <fixed string> <what it proves>
        if grep -qF -- "$1" "$MENU"; then
                return 0
        fi
        echo "FAIL: $2" >&2
        echo "      $MENU does not contain: $1" >&2
        menuFail=1
}
wantMenu 'static void showReforgedArt( void )' \
        "picking Ultra still unties the Reforged art from the Classic box"
wantMenu 'if( detailLevel( index ) == STATIC_GAME_LOD_ULTRA )' \
        "the detail box's Ultra entry unties it"
wantMenu 'if( step == TheGraphicsQualityAnchors[ STATIC_GAME_LOD_ULTRA ] )' \
        "and so does the slider's last step"
wantMenu 'lookQualityCaption( detail >= ULTRADETAIL' \
        "the rail's quality line reads its preset through the measured helper, not beside the word blindly"
wantMenu 'LOOK_QUALITY_BAR_BOTTOM = LOOK_QUALITY_BAR_TOP + lookBoardLength( TouchUI_dp( TOUCH_TARGET_DP ) )' \
        "a phone's quality bar takes a fingertip, not the design's 24 px strip"
[ "$menuFail" -eq 0 ] || exit 1
echo "OK the menu unties the Reforged art at Ultra"
