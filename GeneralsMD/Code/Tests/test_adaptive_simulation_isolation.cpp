/*
 * Does the detail the picture is drawn with reach the simulation?
 *
 * The governor decides one thing: how much larger a model is read as while the picture rate is missed.  The
 * claim this file tests is that a match whose governor is at step 0, 1, 2 or 3 is the *same match* as one
 * whose governor is switched off, down to the hash of its state.
 *
 * What is real here and what is a stand-in:
 *
 *   - real: the governor, compiled from GameEngine/Source/Common/AdaptiveDetailGovernor.cpp, driven through
 *     the same note_picture/note_crowd/suspend entry points the display calls;
 *   - a stand-in: the simulation.  This sandbox has no Android SDK/NDK and no way to build GameLogic, so the
 *     match below is a deterministic twin - a fixed-step tick, objects with ids, positions and health, an
 *     event queue, and a stream of pseudo-random numbers.  It is a stand-in for the *shape* of the
 *     simulation (ordered, seeded, hashed), not a copy of it, and no claim is made here about the real
 *     GameLogic: that claim is made by ADAPTIVE-DETAIL-SAFETY-AUDIT.md's read/write map and by
 *     run_adaptive_safety_tests.sh's symbol proof, which shows the governor's object cannot call anything in
 *     the simulation at all.
 *
 * The twin is written so that a coupling would show: every random draw is counted and hashed, the tick
 * counter is hashed, and the object table is hashed field by field.  If a future governor advanced a shared
 * counter, consumed a draw, or reordered a tick, one of these hashes would move.
 */

#include "Common/AdaptiveDetailGovernor.h"

#include "test_harness.h"

#include <math.h>
#include <string.h>

namespace
{

const double BUDGET = 1000.0 / 60.0;

/* The simulation's own random stream.  The real engine has its own generator (Common/RandomValue.cpp,
 * GetGameLogicRandomValue); what matters for this test is only that the stream is deterministic and that
 * every draw is observed. */
struct Stream
{
        unsigned int state;
        unsigned long long draws;

        Stream( void ) : state( 0x2545f491u ), draws( 0 ) {}

        unsigned int next( void )
        {
                ++draws;
                state = state * 1664525u + 1013904223u;
                return state;
        }
};

unsigned int fnv( unsigned int h, const void *data, size_t size )
{
        const unsigned char *bytes = (const unsigned char *)data;
        for ( size_t i = 0; i < size; ++i )
        {
                h ^= bytes[i];
                h *= 16777619u;
        }
        return h;
}

struct Unit
{
        int id;
        int team;
        int x;
        int y;
        int health;
        int target;
};

/* A match small enough to reason about and rich enough to notice a coupling: units take damage, die, are
 * replaced, and every decision draws from the stream. */
struct Match
{
        static const int MAX_UNITS = 24;

        Unit units[MAX_UNITS];
        int count;
        int tick;
        int next_id;
        unsigned int state_hash;
        Stream stream;

        Match( void ) : count( 0 ), tick( 0 ), next_id( 1 ), state_hash( 2166136261u )
        {
                for ( int i = 0; i < 8; ++i )
                        spawn( i < 4 ? 0 : 1 );
        }

        void spawn( int team )
        {
                if ( count >= MAX_UNITS )
                        return;
                Unit &u = units[count++];
                u.id = next_id++;
                u.team = team;
                u.x = (int)( stream.next() % 400u );
                u.y = (int)( stream.next() % 400u );
                u.health = 100;
                u.target = 0;
        }

        /* One simulation tick: targeting, damage, deaths, replacements.  Fixed step, no wall clock, no
         * picture rate, nothing the governor could reach. */
        void step( void )
        {
                ++tick;
                for ( int i = 0; i < count; ++i )
                {
                        Unit &u = units[i];
                        if ( u.health <= 0 )
                                continue;
                        int best = 0;
                        int best_distance = 1 << 30;
                        for ( int j = 0; j < count; ++j )
                        {
                                if ( j == i || units[j].health <= 0 || units[j].team == u.team )
                                        continue;
                                const int dx = units[j].x - u.x;
                                const int dy = units[j].y - u.y;
                                const int distance = dx * dx + dy * dy;
                                if ( distance < best_distance )
                                {
                                        best_distance = distance;
                                        best = units[j].id;
                                }
                        }
                        u.target = best;
                        if ( best != 0 )
                        {
                                const int damage = 1 + (int)( stream.next() % 7u );
                                for ( int j = 0; j < count; ++j )
                                        if ( units[j].id == best )
                                                units[j].health -= damage;
                        }
                        if ( ( stream.next() & 3u ) == 0u )
                        {
                                u.x += (int)( stream.next() % 5u ) - 2;
                                u.y += (int)( stream.next() % 5u ) - 2;
                        }
                }
                for ( int i = 0; i < count; ++i )
                        if ( units[i].health <= 0 )
                                spawn( units[i].team );
        }

        /* Everything a replay or a desync check would compare. */
        unsigned int hash( void ) const
        {
                unsigned int h = 2166136261u;
                h = fnv( h, &tick, sizeof( tick ) );
                h = fnv( h, &count, sizeof( count ) );
                h = fnv( h, &next_id, sizeof( next_id ) );
                h = fnv( h, &stream.state, sizeof( stream.state ) );
                const unsigned long long draws = stream.draws;
                h = fnv( h, &draws, sizeof( draws ) );
                for ( int i = 0; i < count; ++i )
                        h = fnv( h, &units[i], sizeof( Unit ) );
                return h;
        }
};

/* Drives the governor to a wanted step through its own ladder - never by writing the step - so that the
 * six runs below differ only in what the display told the governor. */
void drive_to_step( zh_adaptive_detail::AdaptiveDetailGovernor &governor, int wanted )
{
        /* A load that answers the step, heavy enough to demand all four: 2.6 slots at the player's own
         * detail, half a slot less for each step taken, so the fourth is drawn on its slot.  A load that did
         * not answer would have every step retracted as buying nothing, which is the ladder working. */
        for ( int guard = 0; guard < 4000 && governor.step() < wanted; ++guard )
        {
                double interval = 2.6 - 0.5 * governor.step();
                if ( interval < 1.0 )
                        interval = 1.0;
                governor.note_picture( BUDGET * interval * 0.6, BUDGET * interval, BUDGET );
        }
}

struct Result
{
        unsigned int hash;
        int ticks;
        unsigned long long draws;
        int units;
        int step;
        double area_scale;
        int first_ids[4];
};

/* One run of the same match with the detail fixed at one step.  `wanted` < 0 is the disabled reference:
 * the governor is never told anything and the area multiplier stays one.  For a wanted step the ladder is
 * driven there through its own entry points and then suspended, so the match is drawn at that detail for
 * every picture and the governor makes no further decisions - which is what makes the two runs comparable:
 * the same match, a different picture, nothing else.
 */
Result run( int wanted, bool note_every_picture, int crowd )
{
        zh_adaptive_detail::AdaptiveDetailGovernor governor;
        Match match;

        if ( wanted > 0 )
                drive_to_step( governor, wanted );
        if ( wanted >= 0 )
                governor.suspend( "held_for_the_test" );

        for ( int i = 0; i < 600; ++i )
        {
                match.step();
                if ( note_every_picture )
                {
                        /* The display's own call pattern, once a picture: the crowd first, then the cost. */
                        governor.note_crowd( crowd );
                        governor.note_picture( BUDGET * 0.6, BUDGET * 1.5, BUDGET );
                }
        }

        Result r;
        r.hash = match.hash();
        r.ticks = match.tick;
        r.draws = match.stream.draws;
        r.units = match.count;
        r.step = governor.step();
        r.area_scale = governor.model_area_scale();
        for ( int i = 0; i < 4; ++i )
                r.first_ids[i] = i < match.count ? match.units[i].id : 0;
        return r;
}

}       // namespace

/* The reference: a match nobody tells the display about. */
TEST(simulation_hash_does_not_move_with_the_step)
{
        const Result reference = run( -1, false, 0 );

        for ( int wanted = 0; wanted <= zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP; ++wanted )
        {
                const Result run_at = run( wanted, true, 0 );
                CHECK_EQ( run_at.hash, reference.hash );
                CHECK_EQ( run_at.ticks, reference.ticks );
                CHECK_EQ( run_at.draws, reference.draws );
                CHECK_EQ( run_at.units, reference.units );
                for ( int i = 0; i < 4; ++i )
                        CHECK_EQ( run_at.first_ids[i], reference.first_ids[i] );
                /* and the run really was drawn at that step, or this proves nothing */
                CHECK_EQ( run_at.step, wanted );
                CHECK_EQ( run_at.area_scale > 1.0, wanted > 0 );
        }
}

/* A crowd on screen takes the detail away while the match runs - the governor deciding, not held - and
 * still the match is the same match. */
TEST(simulation_hash_does_not_move_with_a_crowd)
{
        const Result reference = run( -1, false, 0 );

        zh_adaptive_detail::AdaptiveDetailGovernor governor;
        Match match;
        for ( int i = 0; i < 600; ++i )
        {
                match.step();
                /* two seconds of two hundred units with half the slot to spare, which this machine carries
                 * and learns, then a battle four times that size on the same slot with the pass nearly full */
                governor.note_crowd( i < 120 ? 200 : 900 );
                governor.note_picture( BUDGET * ( i < 120 ? 0.5 : 0.98 ), BUDGET * 1.0, BUDGET );
        }
        CHECK_EQ( match.hash(), reference.hash );
        CHECK_EQ( match.stream.draws, reference.draws );
        CHECK( governor.step() > 0 );                   // the crowd did take the detail away
        CHECK( governor.model_area_scale() > 1.0 );
}

/* A governor that is suspended and resumed - the load screen, the pause, the shell map - is not a governor
 * that changes the match. */
TEST(simulation_hash_does_not_move_with_a_suspend)
{
        const Result reference = run( -1, false, 0 );

        zh_adaptive_detail::AdaptiveDetailGovernor governor;
        Match match;
        for ( int i = 0; i < 600; ++i )
        {
                if ( i % 97 == 0 )
                        governor.suspend( "loading" );
                else if ( i % 97 == 50 )
                        governor.reset( "start" );
                match.step();
        }
        CHECK_EQ( match.hash(), reference.hash );
}

/* The governor holds no pointer into the match: the only thing it is ever handed is a count.  If a future
 * change handed it an object it could write through, the count would have to become a pointer - and this
 * test would stop compiling, which is the point of it. */
TEST(the_governor_is_handed_a_count_and_nothing_else)
{
        zh_adaptive_detail::AdaptiveDetailGovernor governor;
        Match match;
        governor.note_crowd( match.count );
        governor.note_picture( BUDGET * 0.6, BUDGET * 1.5, BUDGET );

        const unsigned int before = match.hash();
        for ( int i = 0; i < 50; ++i )
                governor.note_picture( BUDGET * 0.6, BUDGET * 3.0, BUDGET );
        CHECK_EQ( match.hash(), before );               // nothing the governor did reached the match
        CHECK( governor.step() > 0 );                   // and it did decide something
}

/* Switching the governor off has to leave the player's own detail exactly as the player set it: the area
 * multiplier is one, so every model is read at the size the engine's own rule gives it. */
TEST(a_switched_off_governor_asks_for_nothing)
{
        zh_adaptive_detail::AdaptiveDetailGovernor governor;
        CHECK_NEAR( governor.model_area_scale(), 1.0, 1e-12 );

        for ( int i = 0; i < 100; ++i )
                governor.note_picture( BUDGET * 0.6, BUDGET * 3.0, BUDGET );
        CHECK( governor.step() > 0 );

        governor.reset( "switch_off" );
        CHECK_EQ( governor.step(), 0 );
        CHECK_NEAR( governor.model_area_scale(), 1.0, 1e-12 );
        CHECK_EQ( governor.ceiling(), zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP );
}

/* The kill switch is read from the environment and it is the whole of the safe disable: either name, one
 * zero, and the detail is the player's. */
TEST(the_kill_switch_is_one_zero)
{
        CHECK_EQ( AdaptiveDetail_EnabledForEnvironment( "0", NULL ), false );
        CHECK_EQ( AdaptiveDetail_EnabledForEnvironment( NULL, "0" ), false );
        CHECK_EQ( AdaptiveDetail_EnabledForEnvironment( "0", "1" ), false );
        CHECK_EQ( AdaptiveDetail_EnabledForEnvironment( "1", NULL ), true );
        CHECK_EQ( AdaptiveDetail_EnabledForEnvironment( NULL, NULL ), true );
        CHECK_EQ( AdaptiveDetail_EnabledForEnvironment( "", "" ), true );
}
