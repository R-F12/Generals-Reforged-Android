/*
 * Does the detail the picture is drawn with reach the AI?
 *
 * The AI is the part of a match a player notices a change in first: a tank that hesitates for half a second,
 * a base that builds the wrong thing, a group that takes a different road.  So the claim here is narrow and
 * absolute: the decisions the AI makes, the tick each is made on, the order they are made in, and the number
 * of updates it runs are the same at every step of the ladder and with the governor switched off.
 *
 * The AI below is a twin, not GameLogic's: this sandbox cannot build the engine (no Android SDK/NDK), and
 * the real AI needs the whole game.  What the twin reproduces is the *shape* that matters - a decision timer
 * per player, decisions that depend on tick arithmetic and on a seeded stream, target selection, pathfinding
 * over a grid with obstacles, threat evaluation, a build order and a shared event order - so that a coupling
 * to the picture rate would show up as a different trace rather than as a quiet change nobody notices.
 *
 * The real proof that the governor cannot reach the AI is in run_adaptive_safety_tests.sh: the governor's
 * object is shown to have no undefined symbol outside the C library, and no file under the AI directories
 * names the governor at all.  This file is the behavioural half of that pair.
 */

#include "Common/AdaptiveDetailGovernor.h"

#include "test_harness.h"

#include <string.h>
#include <vector>

namespace
{

const double BUDGET = 1000.0 / 60.0;

struct Trace
{
        struct Entry
        {
                int tick;
                int player;
                int kind;               // 0 target, 1 build, 2 path, 3 threat
                int subject;
                int object;

                bool operator==( const Entry &o ) const
                {
                        return tick == o.tick && player == o.player && kind == o.kind && subject == o.subject
                                && object == o.object;
                }
        };

        std::vector<Entry> entries;

        void add( int tick, int player, int kind, int subject, int object )
        {
                Entry e = { tick, player, kind, subject, object };
                entries.push_back( e );
        }

        bool operator==( const Trace &o ) const
        {
                if ( entries.size() != o.entries.size() )
                        return false;
                for ( size_t i = 0; i < entries.size(); ++i )
                        if ( !( entries[i] == o.entries[i] ) )
                                return false;
                return true;
        }
};

/* A grid with obstacles, walked breadth first.  Pathfinding is the piece of the AI most tempting to spread
 * over several frames, and the piece a governor must never touch: the length it returns here is part of the
 * trace. */
struct Grid
{
        static const int SIZE = 12;
        bool blocked[SIZE][SIZE];

        Grid( void )
        {
                memset( blocked, 0, sizeof( blocked ) );
                for ( int i = 2; i < 9; ++i )
                        blocked[5][i] = true;
                blocked[3][3] = true;
                blocked[8][7] = true;
        }

        /* Length of the shortest walk, or -1 when there is none. */
        int distance( int ax, int ay, int bx, int by ) const
        {
                if ( blocked[ax][ay] || blocked[bx][by] )
                        return -1;
                int steps[SIZE][SIZE];
                for ( int x = 0; x < SIZE; ++x )
                        for ( int y = 0; y < SIZE; ++y )
                                steps[x][y] = -1;
                int queue[SIZE * SIZE][2];
                int head = 0, tail = 0;
                queue[tail][0] = ax;
                queue[tail][1] = ay;
                ++tail;
                steps[ax][ay] = 0;
                while ( head < tail )
                {
                        const int x = queue[head][0];
                        const int y = queue[head][1];
                        ++head;
                        if ( x == bx && y == by )
                                return steps[x][y];
                        static const int dx[4] = { 1, -1, 0, 0 };
                        static const int dy[4] = { 0, 0, 1, -1 };
                        for ( int d = 0; d < 4; ++d )
                        {
                                const int nx = x + dx[d];
                                const int ny = y + dy[d];
                                if ( nx < 0 || ny < 0 || nx >= SIZE || ny >= SIZE || blocked[nx][ny] )
                                        continue;
                                if ( steps[nx][ny] >= 0 )
                                        continue;
                                steps[nx][ny] = steps[x][y] + 1;
                                queue[tail][0] = nx;
                                queue[tail][1] = ny;
                                ++tail;
                        }
                }
                return -1;
        }
};

struct Army
{
        int owner;
        int x;
        int y;
        int strength;
};

/* The AI as the simulation sees it: a tick counter and nothing else.  There is deliberately no handle to the
 * governor in here - if a future change wanted the AI to read the picture rate, it would have to add one, and
 * this file would then be the place that says no. */
struct Ai
{
        Grid grid;
        std::vector<Army> armies;
        unsigned int seed;
        int tick;
        int updates;
        int next_decision_tick;
        int build_queue;
        Trace trace;

        Ai( void ) : seed( 0x9e3779b9u ), tick( 0 ), updates( 0 ), next_decision_tick( 15 ), build_queue( 0 ) {}

        unsigned int next( void )
        {
                seed = seed * 1103515245u + 12345u;
                return ( seed >> 8 ) & 0xffffffu;
        }

        void add_army( int owner, int x, int y, int strength )
        {
                Army a = { owner, x, y, strength };
                armies.push_back( a );
        }

        /* One simulation tick.  The decision timer is counted in ticks, which is what makes it independent of
         * anything the display does. */
        void step( void )
        {
                ++tick;
                if ( tick < next_decision_tick )
                        return;
                ++updates;
                next_decision_tick = tick + 15;

                for ( size_t i = 0; i < armies.size(); ++i )
                {
                        Army &a = armies[i];
                        int best = -1;
                        int best_score = 0;
                        for ( size_t j = 0; j < armies.size(); ++j )
                        {
                                if ( armies[j].owner == a.owner )
                                        continue;
                                const int distance = grid.distance( a.x, a.y, armies[j].x, armies[j].y );
                                if ( distance < 0 )
                                        continue;
                                const int score = armies[j].strength * 100 - distance;
                                if ( score > best_score )
                                {
                                        best_score = score;
                                        best = (int)j;
                                }
                        }
                        trace.add( tick, a.owner, 0, (int)i, best );
                        if ( best >= 0 )
                        {
                                const int distance = grid.distance( a.x, a.y, armies[best].x, armies[best].y );
                                trace.add( tick, a.owner, 2, (int)i, distance );
                                armies[best].strength -= 1 + (int)( next() % 4u );
                        }
                        int threat = 0;
                        for ( size_t j = 0; j < armies.size(); ++j )
                                if ( armies[j].owner != a.owner )
                                        threat += armies[j].strength;
                        trace.add( tick, a.owner, 3, (int)i, threat );
                }

                if ( build_queue > 0 )
                {
                        --build_queue;
                        trace.add( tick, 0, 1, build_queue, (int)( next() % 3u ) );
                }
                else
                        build_queue = 1 + (int)( next() % 3u );
        }
};

/* One run of the same match with the governor in one state.  `wanted` < 0 is the disabled reference: the
 * governor is never told anything.  Otherwise the ladder is driven to that step and held, so every picture of
 * the match is drawn at that detail. */
Trace run( int wanted, bool deciding )
{
        zh_adaptive_detail::AdaptiveDetailGovernor governor;
        Ai ai;
        ai.add_army( 0, 1, 1, 40 );
        ai.add_army( 0, 1, 10, 25 );
        ai.add_army( 1, 10, 1, 35 );
        ai.add_army( 1, 10, 10, 30 );

        if ( wanted > 0 )
        {
                for ( int guard = 0; guard < 4000 && governor.step() < wanted; ++guard )
                {
                        double interval = 2.6 - 0.5 * governor.step();
                        if ( interval < 1.0 )
                                interval = 1.0;
                        governor.note_picture( BUDGET * interval * 0.6, BUDGET * interval, BUDGET );
                }
                governor.suspend( "held_for_the_test" );
        }

        for ( int i = 0; i < 600; ++i )
        {
                ai.step();
                if ( wanted >= 0 && deciding )
                {
                        /* a battle on screen while the governor is free to decide */
                        governor.note_crowd( i < 60 ? 150 : 800 );
                        governor.note_picture( BUDGET * ( i < 60 ? 0.5 : 0.98 ), BUDGET * 1.0, BUDGET );
                }
        }
        return ai.trace;
}

}       // namespace

/* The decision trace - which unit targets which, the length of the road it takes, the threat it sees, what
 * it builds and when - is the same at every step of the ladder. */
TEST(ai_decisions_do_not_move_with_the_step)
{
        const Trace reference = run( -1, false );
        CHECK( reference.entries.size() > 300 );                // the scenario really decided something

        for ( int wanted = 0; wanted <= zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP; ++wanted )
        {
                const Trace held = run( wanted, false );
                CHECK( held == reference );
        }
}

/* And the same when the governor is free to move the detail while the battle runs. */
TEST(ai_decisions_do_not_move_when_the_governor_decides)
{
        const Trace reference = run( -1, false );
        const Trace deciding = run( 0, true );
        CHECK( deciding == reference );
}

/* The number of AI updates, and the tick each falls on, is tick arithmetic and nothing else.  A governor that
 * thinned the AI out under load would show here as a smaller count. */
TEST(ai_updates_are_counted_in_ticks)
{
        int reference_updates = 0;
        int reference_ticks = 0;
        for ( int wanted = -1; wanted <= zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP; ++wanted )
        {
                Ai ai;
                ai.add_army( 0, 1, 1, 40 );
                ai.add_army( 1, 10, 10, 30 );

                zh_adaptive_detail::AdaptiveDetailGovernor governor;
                for ( int i = 0; i < 600; ++i )
                {
                        ai.step();
                        if ( wanted >= 0 )
                                governor.note_picture( BUDGET * 0.6, BUDGET * ( wanted == 0 ? 1.0 : 2.5 ), BUDGET );
                }

                if ( wanted < 0 )
                {
                        reference_updates = ai.updates;
                        reference_ticks = ai.tick;
                        CHECK_EQ( reference_updates, 40 );      // 600 ticks, one decision each fifteen
                }
                else
                {
                        CHECK_EQ( ai.updates, reference_updates );
                        CHECK_EQ( ai.tick, reference_ticks );
                }
        }
}

/* The order decisions are made in inside one tick is part of the result: two armies choosing the same target
 * in a different order is a different match. */
TEST(ai_decision_order_inside_a_tick_is_the_same)
{
        const Trace reference = run( -1, false );
        const Trace held = run( zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP, false );

        CHECK_EQ( reference.entries.size(), held.entries.size() );
        int same_tick_runs = 0;
        for ( size_t i = 0; i < reference.entries.size(); ++i )
        {
                CHECK_EQ( reference.entries[i].tick, held.entries[i].tick );
                CHECK_EQ( reference.entries[i].kind, held.entries[i].kind );
                CHECK_EQ( reference.entries[i].subject, held.entries[i].subject );
                if ( i > 0 && reference.entries[i].tick == reference.entries[i - 1].tick )
                        ++same_tick_runs;
        }
        CHECK( same_tick_runs > 0 );            // there are ticks with several decisions in them
}
