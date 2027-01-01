/*
**      Copyright 2026 İlyas Akın
**      Additional terms under GNU GPL section 7 apply: see LICENSE.md.
**
**      This program is free software: you can redistribute it and/or modify
**      it under the terms of the GNU General Public License as published by
**      the Free Software Foundation, either version 3 of the License, or
**      (at your option) any later version.
**
**      This program is distributed in the hope that it will be useful,
**      but WITHOUT ANY WARRANTY; without even the implied warranty of
**      MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
**      GNU General Public License for more details.
**
**      You should have received a copy of the GNU General Public License
**      along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/
// Added 2026 for the Android port; see NOTICE.md and the git history.
/*
 * Common/DetailScale.h - the ladder the picture's detail is drawn on while the picture rate is missed.
 *
 * What a governor like this can get wrong is never "is it fast".  It is: does one hitch take the detail
 * away, does the detail come back and go away again forever, does it walk down to mush for a load that
 * coarser models cannot help, and does it ever cost the player more than it buys.  Each case below is one
 * of those, on a machine whose picture time answers the detail it is drawn with - which is the only way to
 * tell a ladder that finds its rung from one that slides to the bottom.
 */
#include "test_harness.h"
#include "Common/DetailScale.h"

#include <algorithm>
#include <string.h>

namespace
{

/* A 60 picture cap, the row a phone's box defaults to: 16.6667 ms a picture. */
const double BUDGET = 1000.0 / 60.0;

/* A machine whose picture time follows the detail it is drawn with.  `interval_at_full` is what a picture
        * takes at the player's own detail, in multiples of the budget, and every step takes `relief` of that
        * away down to `floor_fraction`.  `cpu_share` is the part of the interval the pass spends; the rest is
        * the present blocking on the display, which is what a GPU-bound picture looks like from here. */
struct Machine
{
        zh_detail::DetailScale scale;

        void pictures( int count, double interval_at_full, double relief, double floor_fraction, double cpu_share )
        {
                for (int i = 0; i < count; ++i)
                {
                        double interval = interval_at_full - relief * scale.step();
                        if (interval < floor_fraction)
                                interval = floor_fraction;
                        scale.note_picture( BUDGET * interval * cpu_share, BUDGET * interval, BUDGET );
                }
        }

        /** The same, with a crowd on screen: what the last visibility check left visible, every picture. */
        void pictures( int count, double interval_at_full, double relief, double floor_fraction, double cpu_share,
                        int crowd )
        {
                for (int i = 0; i < count; ++i)
                {
                        scale.note_crowd( crowd );
                        double interval = interval_at_full - relief * scale.step();
                        if (interval < floor_fraction)
                                interval = floor_fraction;
                        scale.note_picture( BUDGET * interval * cpu_share, BUDGET * interval, BUDGET );
                }
        }

        /** A steady picture with a crowd on screen. */
        void steady( int count, double interval, double cpu_share, int crowd )
        {
                for (int i = 0; i < count; ++i)
                {
                        scale.note_crowd( crowd );
                        scale.note_picture( BUDGET * interval * cpu_share, BUDGET * interval, BUDGET );
                }
        }

        /** A steady picture, whatever the step: the machine does not answer the detail at all. */
        void steady( int count, double interval, double cpu_share )
        {
                for (int i = 0; i < count; ++i)
                        scale.note_picture( BUDGET * interval * cpu_share, BUDGET * interval, BUDGET );
        }
};

}       // namespace

/* The player's own detail is what a picture that arrives on its slot draws with, and a run that never misses
        * it never moves.  This is the case that has to hold for every machine that is fast enough, or the whole
        * thing is a setting nobody asked for. */
TEST(detail_holds_the_players_own_when_the_picture_is_on_time)
{
        Machine machine;
        machine.steady( 6000, 1.0, 0.35 );      // ten minutes at 60
        CHECK_EQ( machine.scale.step(), 0 );
        CHECK_EQ( machine.scale.particle_steps(), 0 );
        CHECK_NEAR( machine.scale.model_area_scale(), 1.0, 1e-9 );
        CHECK_EQ( machine.scale.ceiling(), zh_detail::DETAIL_SCALE_STEPS - 1 );
}

/* The ladder stops at the rung that meets the rate.  A picture that takes twice its slot at full detail and
        * 1.5 at the first step needs the second, and the governor has to find it, prove it and stay there. */
TEST(detail_finds_the_step_that_meets_the_rate_and_stays_there)
{
        Machine machine;
        machine.pictures( 600, 2.0, 0.5, 1.0, 0.6 );     // ten seconds of a battle too heavy for full detail
        CHECK_EQ( machine.scale.step(), 2 );
        CHECK_NEAR( machine.scale.smoothed_interval_ms() / BUDGET, 1.0, 0.02 );
        CHECK( machine.scale.model_area_scale() > 1.5 );        // walking towards the step's own value
}

/* One hitch is not a battle.  A structure collapsing is a picture six times its slot; a map loading under a
        * match, a pause or a breakpoint is a picture a thousand times it.  Neither may take anything away: the
        * first is answered by the dwell, and the second is clamped to two slots so that a discontinuity is
        * never read as an endless overload. */
TEST(detail_does_not_react_to_one_hitch)
{
        Machine machine;
        machine.steady( 120, 1.0, 0.35 );
        machine.scale.note_picture( BUDGET * 0.5, BUDGET * 6.0, BUDGET );
        machine.steady( 120, 1.0, 0.35 );
        CHECK_EQ( machine.scale.step(), 0 );

        machine.scale.note_picture( BUDGET * 0.5, BUDGET * 1000.0, BUDGET );    // sixteen seconds in one picture
        machine.steady( 120, 1.0, 0.35 );
        CHECK_EQ( machine.scale.step(), 0 );
}

/* And a load sitting on the boundary changes nothing at all: alternating 0.98 and 1.03 of the slot is a
        * picture that is neither missing it nor comfortable in it, and the detail must not breathe. */
TEST(detail_never_oscillates_inside_the_band)
{
        // the ladder first, so the band is judged from a step the governor had to take
        Machine machine;
        machine.pictures( 300, 2.0, 0.5, 1.0, 0.6 );
        CHECK_EQ( machine.scale.step(), 2 );
        machine.steady( 20000, 1.03, 0.8 );             // 3% late, and the pass already spends most of the slot
        CHECK_EQ( machine.scale.step(), 2 );

        // and a fresh one never leaves its first step for a load that is under the band either
        Machine just_inside;
        just_inside.steady( 20000, 1.04, 0.5 );         // 4% over, under the 5% the governor answers
        CHECK_EQ( just_inside.scale.step(), 0 );
}

/* The detail comes back when the machine has room again, one step at a time and only after the long dwell:
        * three and a half seconds of the picture arriving on time with a quarter of the slot spare, per step. */
TEST(detail_comes_back_when_the_machine_recovers)
{
        Machine machine;
        machine.pictures( 300, 2.0, 0.5, 1.0, 0.6 );     // five seconds: the ladder has taken both steps
        CHECK_EQ( machine.scale.step(), 2 );

        machine.steady( 60, 1.0, 0.3 );         // one second of quiet: the first step comes back
        CHECK_EQ( machine.scale.step(), 1 );
        machine.steady( 240, 1.0, 0.3 );                // four seconds more: the second
        CHECK_EQ( machine.scale.step(), 0 );
        machine.steady( 600, 1.0, 0.3 );                // and it stays at the player's own, not under it
        CHECK_EQ( machine.scale.step(), 0 );
        CHECK_NEAR( machine.scale.model_area_scale(), 1.0, 1e-9 );
}

/* A pass that already spends 95% of its slot has no room for the next tick's work, so the picture is
        * answered before it misses rather than after.  Waiting for the miss is what a frame counter does. */
TEST(detail_steps_down_when_the_pass_has_no_room_left)
{
        Machine machine;
        machine.pictures( 600, 1.0, 0.12, 0.5, 1.0 );    // the pass is the whole interval: no present block
        CHECK( machine.scale.step() > 0 );
}

/* The load is in the logic: coarser models do not make the picture any cheaper, so the step is given back
        * and never taken again in this match.  This is the case that keeps a governor from walking to mush
        * for a problem it cannot fix. */
TEST(detail_gives_the_detail_back_when_the_step_bought_nothing)
{
        Machine machine;
        machine.steady( 6000, 2.0, 0.6 );               // a hundred seconds, and the picture never improves
        CHECK_EQ( machine.scale.step(), 0 );
        CHECK_EQ( machine.scale.ceiling(), 0 );         // the first step was tried and refused
        CHECK_NEAR( machine.scale.model_area_scale(), 1.0, 1e-9 );
}

/* A step up that has to be undone is remembered: the next probe waits twice as long, so a machine that can
        * only just not afford the detail does not breathe every four seconds. */
TEST(detail_backs_off_when_a_step_up_fails)
{
        Machine machine;
        machine.pictures( 600, 2.0, 0.5, 1.0, 0.6 );     // the ladder settles at step 2, having probed once
        CHECK_EQ( machine.scale.step(), 2 );
        const double first = machine.scale.up_dwell_ms();
        CHECK( first > 3500.0 );                        // the first probe of the run was undone, so it doubled

        // the next probe finds that the machine cannot afford step 1 either: it goes back, and the wait
        // before the one after it doubles again
        machine.pictures( 480, 2.0, 0.5, 1.0, 0.6 );     // eight seconds, two probes' worth of headroom
        CHECK_EQ( machine.scale.step(), 2 );
        CHECK( machine.scale.up_dwell_ms() > first );
}

/* Nothing in the run has said what a picture should take -noFPSLimit, -turbo, -headless - so there is no
        * miss to judge and the detail is left exactly where the player put it. */
TEST(detail_leaves_the_picture_alone_without_a_rate_to_hold)
{
        zh_detail::DetailScale scale;
        for (int i = 0; i < 600; ++i)
                scale.note_picture( 40.0, 40.0, 0.0 );
        CHECK_EQ( scale.step(), 0 );
        CHECK_NEAR( scale.model_area_scale(), 1.0, 1e-9 );
        CHECK_NEAR( scale.clock_ms(), 0.0, 1e-9 );
}

/* The area scale walks to its step instead of jumping: a change of step is a handful of pictures of models
        * getting coarser, not one picture of every model on the map switching level at once. */
TEST(detail_walks_the_area_scale_to_its_step)
{
        Machine machine;
        machine.pictures( 600, 2.0, 0.5, 1.0, 0.6 );
        const int step = machine.scale.step();
        CHECK( step > 0 );

        zh_detail::DetailScale scale;
        scale.note_picture( BUDGET * 0.2, BUDGET * 4.0, BUDGET );       // over: the down dwell starts
        double previous = scale.model_area_scale();
        double largest_step = 0.0;
        for (int i = 0; i < 400; ++i)
        {
                scale.note_picture( BUDGET * 0.2, BUDGET * 4.0, BUDGET );
                largest_step = std::max( largest_step, scale.model_area_scale() - previous );
                previous = scale.model_area_scale();
        }
        CHECK( largest_step <= 0.02 + 1e-9 );
        CHECK_NEAR( scale.model_area_scale(), zh_detail::DetailScale::step_area_scale( scale.step() ), 1e-9 );
}

/* A crowd the picture is comfortable with is what the machine carries, so it costs nothing: detail taken
        * away for a load that was never there is detail the player lost for nothing.  The capacity is learned
        * from the pictures that had a quarter of the slot spare, and it is learned per step - a coarser step
        * carries more objects, which is the whole point of taking it. */
TEST(detail_learns_the_crowd_the_picture_carries)
{
        Machine machine;
        machine.steady( 1200, 1.0, 0.35, 60 );          // twenty seconds with sixty objects, room to spare
        CHECK_NEAR( machine.scale.crowd_capacity(), 60.0, 0.5 );
        CHECK( !machine.scale.crowded() );

        machine.steady( 1200, 1.0, 0.35, 400 );         // the crowd multiplies and the picture is still fine
        CHECK_NEAR( machine.scale.crowd_capacity(), 400.0, 5.0 );
        CHECK_EQ( machine.scale.step(), 0 );            // and nothing was taken away for it
}

/* A crowd past the capacity with the slot nearly spent is a miss that has not happened yet, and it is answered
        * in two pictures instead of the third of a second the frame time would take - before the stutter.  The
        * picture in this test never misses its slot once. */
TEST(detail_steps_down_before_the_crowd_misses_the_slot)
{
        Machine machine;
        machine.steady( 1200, 1.0, 0.35, 60 );          // the capacity: sixty objects with room to spare
        int stepped_at = -1;
        for (int i = 0; i < 40; ++i)
        {
                machine.steady( 1, 1.0, 0.90, 400 );    // 90% of the slot in the pass, on time, four times the crowd
                if (stepped_at < 0 && machine.scale.step() > 0)
                        stepped_at = i;
        }
        CHECK_EQ( machine.scale.step(), 1 );
        CHECK( stepped_at > 0 && stepped_at <= 20 );    // within a third of a second, not after a third of misses
        CHECK( machine.scale.smoothed_interval_ms() <= BUDGET * 1.05 ); // and the slot was never missed

        // the frame-time rule alone is still waiting at this point: it needs a third of a second of misses
        zh_detail::DetailScale without;
        for (int i = 0; i < 40; ++i)
                without.note_picture( BUDGET * 0.90, BUDGET * 1.0, BUDGET );
        CHECK_EQ( without.step(), 0 );
}

/* A battle that is still that big is not a machine that has recovered: the picture is comfortable at the
        * step the ladder took *because* it took it, and the way up asks whether the finer step would carry the
        * same crowd.  It would not, so the detail stays where it was put for as long as the battle lasts. */
TEST(detail_does_not_come_back_while_the_crowd_is_still_heavy)
{
        Machine machine;
        machine.steady( 1200, 1.0, 0.35, 60 );
        machine.steady( 40, 1.0, 0.90, 400 );
        CHECK_EQ( machine.scale.step(), 1 );
        machine.steady( 2400, 0.95, 0.35, 400 );        // forty seconds on time at this step, crowd unchanged
        CHECK_EQ( machine.scale.step(), 1 );
        CHECK( !machine.scale.crowded() );              // this step carries it: the crowd is not what holds the detail
        CHECK( machine.scale.crowd_capacity( 1 ) > machine.scale.crowd_capacity( 0 ) );  // and it carries more than the finer one
}

/* And when the crowd thins back to what the machine carried at the player's own detail, the detail comes back
        * the normal way: the long dwell, then the step. */
TEST(detail_comes_back_when_the_crowd_thins)
{
        Machine machine;
        machine.steady( 1200, 1.0, 0.35, 60 );
        machine.steady( 40, 1.0, 0.90, 400 );
        CHECK_EQ( machine.scale.step(), 1 );
        machine.steady( 2400, 0.95, 0.35, 400 );
        CHECK_EQ( machine.scale.step(), 1 );

        machine.steady( 60, 0.95, 0.35, 40 );           // one second of a thin crowd: not yet
        CHECK_EQ( machine.scale.step(), 1 );
        machine.steady( 300, 0.95, 0.35, 40 );          // five seconds: the long dwell has been earned
        CHECK_EQ( machine.scale.step(), 0 );
}

/* A run whose scene says nothing about the crowd is the run this ladder was before the crowd existed: the
        * frame-time rules and no others.  -1 is 'unknown', and a step nothing was ever learned at never blocks
        * the way back up. */
TEST(detail_ignores_an_unknown_crowd)
{
        Machine unknown;
        for (int i = 0; i < 1200; ++i)
        {
                unknown.scale.note_crowd( -1 );
                unknown.scale.note_picture( BUDGET * 0.35, BUDGET * 1.0, BUDGET );
        }
        CHECK_NEAR( unknown.scale.crowd_capacity(), 0.0, 1e-9 );
        CHECK( !unknown.scale.crowded() );

        // a load that has to be answered still is, exactly as it was before there was a crowd to ask about
        unknown.pictures( 600, 2.0, 0.5, 1.0, 0.6 );
        CHECK( unknown.scale.step() > 0 );
        unknown.steady( 1200, 1.0, 0.3 );
        CHECK_EQ( unknown.scale.step(), 0 );
}

/* The ladder's own shape: each step reads a model as larger on the screen than the one before it, and no
        * step asks for less than the player's own detail. */
TEST(detail_area_scale_rises_with_every_step)
{
        CHECK_NEAR( zh_detail::DetailScale::step_area_scale( 0 ), 1.0, 1e-9 );
        for (int step = 1; step < zh_detail::DETAIL_SCALE_STEPS; ++step)
                CHECK( zh_detail::DetailScale::step_area_scale( step ) > zh_detail::DetailScale::step_area_scale( step - 1 ) );
        // out of range answers the ends rather than reading past the table
        CHECK_NEAR( zh_detail::DetailScale::step_area_scale( -3 ), 1.0, 1e-9 );
        CHECK_NEAR( zh_detail::DetailScale::step_area_scale( 99 ),
                zh_detail::DetailScale::step_area_scale( zh_detail::DETAIL_SCALE_STEPS - 1 ), 1e-9 );
}

/* The line the log gets names the step, what it draws with and what the picture is doing, so a report of a
        * match that looked worse than the options said is answerable. */
TEST(detail_describes_itself)
{
        Machine machine;
        machine.pictures( 600, 2.0, 0.5, 1.0, 0.6 );
        char line[ 256 ];
        machine.scale.describe( line, sizeof( line ) );
        CHECK( strstr( line, "step 2 of 3" ) != NULL );
        CHECK( strstr( line, "model area" ) != NULL );
        CHECK( strstr( line, "load" ) != NULL );

        zh_detail::DetailScale fresh;
        fresh.describe( line, sizeof( line ) );
        CHECK( strstr( line, "step 0 of 3" ) != NULL );
}

/* A reset is a new match: the detail goes back to the player's own, and a step the last match refused is
        * forgotten with it. */
TEST(detail_reset_forgets_the_match)
{
        Machine machine;
        machine.steady( 6000, 2.0, 0.6 );
        CHECK_EQ( machine.scale.ceiling(), 0 );

        machine.scale.reset( "a new match" );
        CHECK_EQ( machine.scale.step(), 0 );
        CHECK_EQ( machine.scale.ceiling(), zh_detail::DETAIL_SCALE_STEPS - 1 );
        CHECK_NEAR( machine.scale.model_area_scale(), 1.0, 1e-9 );
        CHECK_NEAR( machine.scale.clock_ms(), 0.0, 1e-9 );
        CHECK_EQ( machine.scale.smoothed_pass_ms(), 0.0 );
}
