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
 * Common/AdaptiveDetailGovernor.h - the ladder the picture's detail is drawn on while the picture rate
 * this run asked for is being missed.
 *
 * What a governor like this can get wrong is never "is it fast".  It is: does one hitch take the detail
 * away, does the detail come back and go away again forever, does it walk down to mush for a load that
 * coarser models cannot help, does a pause earn the detail back, and does it ever act on a number nobody
 * measured.  Each case below is one of those, on a machine whose picture time answers the detail it is
 * drawn with - which is the only way to tell a ladder that finds its rung from one that slides to the
 * bottom.
 *
 * None of this needs Android, a display, GLES or Vulkan: the governor is handed the three numbers a
 * picture produces, which is the whole of its input.  The wiring (the display feeding it the pacer's own
 * numbers, the scene reading the step, and no file in GameLogic or GameNetwork ever reading it) is
 * checked by Tests/run_adaptive_detail_governor_test.sh.
 */
#include "test_harness.h"
#include "Common/AdaptiveDetailGovernor.h"

#include <algorithm>
#include <math.h>
#include <string.h>

namespace
{

/* A 60 picture cap, the row a phone's box defaults to: 16.6667 ms a picture. */
const double BUDGET = 1000.0 / 60.0;

/* A machine whose picture time follows the detail it is drawn with.  `interval_at_full` is what a picture
 * takes at the player's own detail, in multiples of the budget, and every step takes `relief` of that away
 * down to `floor_fraction`.  `cpu_share` is the part of the interval the pass spends; the rest is the
 * present blocking on the display, which is what a GPU-bound picture looks like from here. */
struct Machine
{
        zh_adaptive_detail::AdaptiveDetailGovernor governor;
        double budget;

        explicit Machine( double picture_budget = BUDGET ) : budget( picture_budget ) {}

        void pictures( int count, double interval_at_full, double relief, double floor_fraction, double cpu_share )
        {
                for ( int i = 0; i < count; ++i )
                {
                        double interval = interval_at_full - relief * governor.step();
                        if ( interval < floor_fraction )
                                interval = floor_fraction;
                        governor.note_picture( budget * interval * cpu_share, budget * interval, budget );
                }
        }

        /* A steady picture, whatever the step: the machine does not answer the detail at all. */
        void steady( int count, double interval, double cpu_share )
        {
                for ( int i = 0; i < count; ++i )
                        governor.note_picture( budget * interval * cpu_share, budget * interval, budget );
        }

        /* The same picture with a crowd on screen: what the last visibility check left visible, every
         * picture. */
        void steady( int count, double interval, double cpu_share, int crowd )
        {
                for ( int i = 0; i < count; ++i )
                {
                        governor.note_crowd( crowd );
                        governor.note_picture( budget * interval * cpu_share, budget * interval, budget );
                }
        }

        /* One picture described by hand: a hitch, a breakpoint, a sample nobody measured. */
        void one( double pass_ms, double interval_ms )
        {
                governor.note_picture( pass_ms, interval_ms, budget );
        }
};

}       // namespace

/* The player's own detail is what a picture that arrives on its slot draws with, and a run that never
 * misses it never moves.  This is the case that has to hold for every machine that is fast enough, or the
 * whole thing is a setting nobody asked for. */
TEST(governor_holds_the_players_own_when_the_picture_is_on_time)
{
        Machine machine;
        machine.steady( 6000, 1.0, 0.35 );      // ten minutes at 60
        CHECK_EQ( machine.governor.step(), 0 );
        CHECK_NEAR( machine.governor.model_area_scale(), 1.0, 1e-9 );
        CHECK_EQ( machine.governor.ceiling(), zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP );
        CHECK_STR( machine.governor.trigger(), "start" );
        CHECK_STR( machine.governor.recovery(), "idle" );
}

/* The ladder stops at the rung that meets the rate.  A picture that takes twice its slot at full detail
 * and 1.5 at the first step needs the second, and the governor has to find it, prove it and stay there. */
TEST(governor_finds_the_step_that_meets_the_rate_and_stays_there)
{
        Machine machine;
        machine.pictures( 600, 2.0, 0.5, 1.0, 0.6 );     // ten seconds of a battle too heavy for full detail
        CHECK_EQ( machine.governor.step(), 2 );
        CHECK_NEAR( machine.governor.smoothed_interval_ms() / BUDGET, 1.0, 0.02 );
        CHECK( machine.governor.model_area_scale() > 1.5 );     // walking towards the step's own value
        // nothing was refused: the step it settled on is still the coarsest it may take
        CHECK_EQ( machine.governor.ceiling(), zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP );
        CHECK_EQ( machine.governor.rejected_steps(), 0u );
}

/* One step at a time, and never two changes close together: a governor that jumped to the bottom of the
 * ladder on the first heavy picture would be reacting to a moment, not to a load. */
TEST(governor_takes_one_step_at_a_time)
{
        Machine machine;
        int previous = machine.governor.step();
        int changes = 0;
        for ( int i = 0; i < 900; ++i )         // fifteen seconds of a picture eight times its slot, improving per step
        {
                double interval = 8.0 - 2.0 * machine.governor.step();
                if ( interval < 1.0 )
                        interval = 1.0;
                machine.governor.note_picture( BUDGET * interval * 0.6, BUDGET * interval, BUDGET );
                const int step = machine.governor.step();
                CHECK( step - previous <= 1 );
                CHECK( previous - step <= 1 );
                if ( step != previous )
                        ++changes;
                previous = step;
        }
        CHECK( changes >= 3 );                          // it did walk, rather than sit at the bottom
}

/* The detail comes back when the machine has room again, one step at a time and only after the long dwell:
 * three and a half seconds of the picture arriving on time with a quarter of the slot spare, per step. */
TEST(governor_comes_back_when_the_machine_recovers)
{
        Machine machine;
        machine.pictures( 300, 2.0, 0.5, 1.0, 0.6 );     // five seconds: the ladder has taken both steps
        CHECK_EQ( machine.governor.step(), 2 );

        machine.steady( 60, 1.0, 0.3 );         // one second of quiet: the first step comes back
        CHECK_EQ( machine.governor.step(), 1 );
        machine.steady( 240, 1.0, 0.3 );                // four seconds more: the second
        CHECK_EQ( machine.governor.step(), 0 );
        machine.steady( 600, 1.0, 0.3 );                // and it stays at the player's own, not under it
        CHECK_EQ( machine.governor.step(), 0 );
        CHECK_NEAR( machine.governor.model_area_scale(), 1.0, 1e-9 );
        CHECK_STR( machine.governor.trigger(), "recovered" );
}

/* A pass that already spends 95% of its slot has no room for the next tick's work, so the picture is
 * answered before it misses rather than after.  Waiting for the miss is what a frame counter does. */
TEST(governor_steps_down_when_the_pass_has_no_room_left)
{
        Machine machine;
        machine.pictures( 600, 1.0, 0.12, 0.5, 1.0 );    // the pass is the whole interval: no present block
        CHECK( machine.governor.step() > 0 );
        CHECK_STR( machine.governor.trigger(), "pass_has_no_room" );
}

/* And a load sitting on the boundary changes nothing at all: a picture that is neither missing its slot
 * nor comfortable in it must not make the detail breathe. */
TEST(governor_never_oscillates_inside_the_band)
{
        // the ladder first, so the band is judged from a step the governor had to take
        Machine machine;
        machine.pictures( 300, 2.0, 0.5, 1.0, 0.6 );
        CHECK_EQ( machine.governor.step(), 2 );
        machine.steady( 20000, 1.03, 0.8 );             // 3% late, and the pass already spends most of the slot
        CHECK_EQ( machine.governor.step(), 2 );

        // and a fresh one never leaves its first step for a load that is under the band either
        Machine just_inside;
        just_inside.steady( 20000, 1.04, 0.5 );         // 4% over, under the 5% the governor answers
        CHECK_EQ( just_inside.governor.step(), 0 );
}

/* One hitch is not a battle.  A structure collapsing is a picture six times its slot; a map loading under
 * a match, a pause or a breakpoint is a picture a thousand times it.  Neither may take anything away. */
TEST(governor_ignores_a_single_frame_hitch)
{
        Machine machine;
        machine.steady( 120, 1.0, 0.35 );
        machine.one( BUDGET * 0.5, BUDGET * 6.0 );
        machine.steady( 120, 1.0, 0.35 );
        CHECK_EQ( machine.governor.step(), 0 );

        machine.one( BUDGET * 0.5, BUDGET * 1000.0 );    // sixteen seconds in one picture
        machine.steady( 120, 1.0, 0.35 );
        CHECK_EQ( machine.governor.step(), 0 );
}

/* A breakpoint is not a load either, and the smoothing must not carry it forward: a five-second pass
 * folded into the mean would sit above the no-room test for the next thirty pictures and be answered with
 * a step down the ladder that nothing in the match asked for. */
TEST(governor_ignores_a_debugger_break)
{
        Machine machine;
        machine.steady( 120, 1.0, 0.35 );
        machine.one( 5000.0, 5000.0 );                  // five seconds inside one pass
        machine.steady( 120, 1.0, 0.35 );
        CHECK_EQ( machine.governor.step(), 0 );
        CHECK( machine.governor.smoothed_pass_ms() < BUDGET * 0.5 );
        CHECK_STR( machine.governor.trigger(), "start" );       // the stall was never judged at all
}

/* A suspended picture is one nobody is watching: the load screen, the map load, the shell map.  It neither
 * earns a step nor proves one, and the step it interrupted is exactly where it was afterwards. */
TEST(governor_ignores_the_load_screen_and_the_shell_map)
{
        Machine machine;
        machine.pictures( 300, 2.0, 0.5, 1.0, 0.6 );
        CHECK_EQ( machine.governor.step(), 2 );

        const double before = machine.governor.smoothed_interval_ms();
        const double clock = machine.governor.clock_ms();
        for ( int i = 0; i < 600; ++i )         // ten seconds of a load screen, every picture horrible
        {
                machine.governor.suspend( "loading" );
                CHECK_EQ( machine.governor.step(), 2 );
        }
        CHECK_STR( machine.governor.trigger(), "loading" );
        CHECK_NEAR( machine.governor.smoothed_interval_ms(), before, 1e-12 );   // the load taught it nothing
        CHECK_NEAR( machine.governor.clock_ms(), clock, 1e-12 );                // and cost it no time

        // the load ends and the match is quiet: the detail comes back as it would have without the load
        machine.steady( 300, 1.0, 0.3 );
        CHECK_EQ( machine.governor.step(), 1 );
}

/* A paused match draws the same picture over and over at a rate nobody is watching, and its headroom is
 * not evidence that the machine could afford the detail: a pause must not earn a step back. */
TEST(governor_does_not_earn_detail_during_a_pause)
{
        Machine machine;
        machine.pictures( 300, 2.0, 0.5, 1.0, 0.6 );
        CHECK_EQ( machine.governor.step(), 2 );

        for ( int i = 0; i < 1800; ++i )        // thirty seconds paused
        {
                machine.governor.suspend( "paused" );
                CHECK_EQ( machine.governor.step(), 2 );
        }
        CHECK_STR( machine.governor.trigger(), "paused" );

        // a second of quiet after the pause is not thirty seconds of it
        machine.steady( 30, 1.0, 0.3 );
        CHECK_EQ( machine.governor.step(), 2 );
}

/* Nothing in the run has said what a picture should take -noFPSLimit, -turbo, -headless - so there is no
 * miss to judge and the detail is left exactly where the player put it. */
TEST(governor_leaves_the_picture_alone_without_a_rate_to_hold)
{
        zh_adaptive_detail::AdaptiveDetailGovernor governor;
        for ( int i = 0; i < 600; ++i )
                governor.note_picture( 40.0, 40.0, 0.0 );
        CHECK_EQ( governor.step(), 0 );
        CHECK_NEAR( governor.model_area_scale(), 1.0, 1e-9 );
        CHECK_NEAR( governor.clock_ms(), 0.0, 1e-9 );
        CHECK_STR( governor.trigger(), "held_no_budget" );
}

/* The rate the player asked for is the only thing that changes: 30, 60, 90 and 120 pictures a second all
 * hold their own slot with the same ladder and the same rules. */
TEST(governor_holds_thirty_sixty_ninety_and_a_hundred_and_twenty)
{
        const int rates[] = { 30, 60, 90, 120 };
        for ( int i = 0; i < (int)( sizeof( rates ) / sizeof( rates[ 0 ] ) ); ++i )
        {
                Machine machine( 1000.0 / rates[ i ] );
                machine.pictures( rates[ i ] * 10, 2.0, 0.5, 1.0, 0.6 );       // ten seconds, twice its slot at full
                CHECK_EQ( machine.governor.step(), 2 );
                CHECK_NEAR( machine.governor.smoothed_interval_ms() / machine.budget, 1.0, 0.02 );
                CHECK_NEAR( machine.governor.budget_ms(), machine.budget, 1e-9 );

                // and a rate that is being met at full detail moves nothing at that rate either
                Machine quiet( 1000.0 / rates[ i ] );
                quiet.steady( rates[ i ] * 10, 1.0, 0.4 );
                CHECK_EQ( quiet.governor.step(), 0 );
        }
}

/* The ladder ends.  No load, however long, draws a model below the coarsest step, and the area scale
 * never passes that step's value. */
TEST(governor_caps_at_its_coarsest_step)
{
        Machine machine;
        machine.pictures( 6000, 12.0, 1.0, 1.0, 0.5 );  // a hundred seconds of a machine that cannot cope
        CHECK_EQ( machine.governor.step(), zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP );
        CHECK_NEAR( machine.governor.model_area_scale(),
                zh_adaptive_detail::AdaptiveDetailGovernor::step_area_scale( zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP ), 1e-9 );
        CHECK_EQ( machine.governor.ceiling(), zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP );
}

/* The load is in the logic: coarser models do not make the picture any cheaper, so the step is given back
 * and never taken again in this match.  This is the case that keeps a governor from walking to mush for a
 * problem it cannot fix. */
TEST(governor_gives_the_detail_back_when_the_step_bought_nothing)
{
        Machine machine;
        machine.steady( 6000, 2.0, 0.6 );               // a hundred seconds, and the picture never improves
        CHECK_EQ( machine.governor.step(), 0 );
        CHECK_EQ( machine.governor.ceiling(), 0 );      // the first step was tried and refused
        CHECK( ( machine.governor.rejected_steps() & ( 1u << 1 ) ) != 0 );      // and step 1 is the one refused
        CHECK_STR( machine.governor.trial(), "retracted" );
        CHECK_STR( machine.governor.trigger(), "step_bought_nothing" );
        CHECK_NEAR( machine.governor.model_area_scale(), 1.0, 1e-9 );
}

/* A step up that has to be undone is remembered: the next probe waits twice as long, so a machine that can
 * only just not afford the detail does not breathe every four seconds.  The wait doubles out to a minute. */
TEST(governor_backs_off_when_a_step_up_fails)
{
        Machine machine;
        machine.pictures( 600, 2.0, 0.5, 1.0, 0.6 );     // the ladder settles at step 2, having probed once
        CHECK_EQ( machine.governor.step(), 2 );
        const double first = machine.governor.up_dwell_ms();
        CHECK( first > 3500.0 );                        // the first probe of the run was undone, so it doubled
        CHECK_STR( machine.governor.recovery(), "backed_off" );

        machine.pictures( 480, 2.0, 0.5, 1.0, 0.6 );     // eight seconds, two probes' worth of headroom
        CHECK_EQ( machine.governor.step(), 2 );
        CHECK( machine.governor.up_dwell_ms() > first );

        // and the wait stops at a minute: a machine that keeps failing is asked once a minute, not never
        for ( int i = 0; i < 40; ++i )
                machine.pictures( 600, 2.0, 0.5, 1.0, 0.6 );
        CHECK( machine.governor.up_dwell_ms() <= 60000.0 + 1e-9 );
        CHECK( machine.governor.up_dwell_ms() >= 56000.0 );
}

/* A step is not judged on a pass the pacer never measured.  With the cap off there is no picture start to
 * measure a pass against, so the governor is handed 0: the interval is still the picture the player saw,
 * and the pass rules must not fire on a zero nobody measured. */
TEST(governor_does_not_judge_a_pass_it_did_not_measure)
{
        Machine machine;
        machine.pictures( 300, 2.0, 0.5, 1.0, 0.6 );
        CHECK_EQ( machine.governor.step(), 2 );

        for ( int i = 0; i < 30; ++i )                  // half a second of an uncapped run, on its slot
                machine.governor.note_picture( 0.0, BUDGET, BUDGET );
        CHECK_EQ( machine.governor.pass_measured(), false );
        CHECK_EQ( machine.governor.step(), 2 );         // half a second is not the three and a half a step needs

        for ( int i = 0; i < 900; ++i )                 // fifteen seconds more: the headroom is real
                machine.governor.note_picture( 0.0, BUDGET, BUDGET );
        CHECK( machine.governor.step() < 2 );           // so the detail it took away comes back
        CHECK_NEAR( machine.governor.pass_ms(), 0.0, 1e-9 );
}

/* Nothing acts on a sample that is not a sample: a NaN, an infinity, a negative time.  A device whose
 * clock wrapped or whose timer lied must leave the detail where it was, not walk the ladder. */
TEST(governor_rejects_invalid_samples)
{
        zh_adaptive_detail::AdaptiveDetailGovernor governor;
        const double nan = 0.0 / 0.0;
        const double inf = 1.0 / 0.0;

        for ( int i = 0; i < 600; ++i )
        {
                governor.note_picture( nan, BUDGET, BUDGET );
                governor.note_picture( BUDGET * 0.3, nan, BUDGET );
                governor.note_picture( inf, BUDGET * 4.0, BUDGET );
                governor.note_picture( -5.0, -5.0, BUDGET );
                governor.note_picture( BUDGET * 0.3, BUDGET, nan );
                governor.note_picture( BUDGET * 0.3, BUDGET, -1.0 );
        }
        CHECK_EQ( governor.step(), 0 );
        CHECK_NEAR( governor.model_area_scale(), 1.0, 1e-9 );
}

/* The area scale walks to its step instead of jumping: a change of step is a handful of pictures of models
 * getting coarser, not one picture of every model on the map switching level at once. */
TEST(governor_walks_the_area_scale_to_its_step)
{
        Machine machine;
        machine.pictures( 600, 2.0, 0.5, 1.0, 0.6 );
        const int step = machine.governor.step();
        CHECK( step > 0 );

        zh_adaptive_detail::AdaptiveDetailGovernor governor;
        governor.note_picture( BUDGET * 0.2, BUDGET * 4.0, BUDGET );    // over: the down dwell starts
        double previous = governor.model_area_scale();
        double largest_step = 0.0;
        for ( int i = 0; i < 400; ++i )
        {
                governor.note_picture( BUDGET * 0.2, BUDGET * 4.0, BUDGET );
                largest_step = std::max( largest_step, governor.model_area_scale() - previous );
                previous = governor.model_area_scale();
        }
        CHECK( largest_step <= 0.02 + 1e-9 );
        CHECK_NEAR( governor.model_area_scale(),
                zh_adaptive_detail::AdaptiveDetailGovernor::step_area_scale( governor.step() ), 1e-9 );
}

/* The ladder's own shape: each step reads a model as larger on the screen than the one before it, and no
 * step asks for less than the player's own detail.  The four values are the reference ladder, kept as the
 * starting point the measured behaviour of everything above is stated against. */
TEST(governor_area_scale_rises_with_every_step)
{
        typedef zh_adaptive_detail::AdaptiveDetailGovernor Governor;
        CHECK_NEAR( Governor::step_area_scale( 0 ), 1.00, 1e-9 );
        CHECK_NEAR( Governor::step_area_scale( 1 ), 1.25, 1e-9 );
        CHECK_NEAR( Governor::step_area_scale( 2 ), 1.55, 1e-9 );
        CHECK_NEAR( Governor::step_area_scale( 3 ), 1.90, 1e-9 );
        for ( int step = 1; step < zh_adaptive_detail::ADAPTIVE_DETAIL_STEPS; ++step )
                CHECK( Governor::step_area_scale( step ) > Governor::step_area_scale( step - 1 ) );
        // out of range answers the ends rather than reading past the table
        CHECK_NEAR( Governor::step_area_scale( -3 ), 1.0, 1e-9 );
        CHECK_NEAR( Governor::step_area_scale( 99 ),
                Governor::step_area_scale( zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP ), 1e-9 );
}

/* The line the log gets is the whole report: the backend, the step, what it draws with, the particle
 * policy, the three numbers the decision came from, and how the last decision is being judged.  A report
 * of a match that looked worse than the options said has to be answerable from this line alone. */
TEST(governor_describes_itself)
{
        Machine machine;
        machine.pictures( 600, 2.0, 0.5, 1.0, 0.6 );
        machine.governor.set_backend( "gles" );
        char line[ 512 ];
        machine.governor.describe( line, sizeof( line ) );

        CHECK( strstr( line, "[ADAPTIVE-DETAIL]" ) == line );
        CHECK( strstr( line, "backend=gles" ) != NULL );
        CHECK( strstr( line, "step=2/3" ) != NULL );
        CHECK( strstr( line, "model_scale=" ) != NULL );
        CHECK( strstr( line, "particles=held" ) != NULL );
        CHECK( strstr( line, "load=" ) != NULL );
        CHECK( strstr( line, "domain=rendering" ) != NULL );
        CHECK( strstr( line, "elapsed_ms=" ) != NULL );
        CHECK( strstr( line, "budget_ms=" ) != NULL );
        CHECK( strstr( line, "interval_ms=" ) != NULL );
        CHECK( strstr( line, "pass_ms=" ) != NULL );
        CHECK( strstr( line, "reason=" ) != NULL );
        CHECK( strstr( line, "decision=" ) != NULL );
        CHECK( strstr( line, "trial=" ) != NULL );
        CHECK( strstr( line, "gain=" ) != NULL );
        CHECK( strstr( line, "rejected_steps=none" ) != NULL );
        CHECK( strstr( line, "recovery=" ) != NULL );

        // a backend nobody set is reported as unknown rather than as an empty field
        zh_adaptive_detail::AdaptiveDetailGovernor fresh;
        fresh.describe( line, sizeof( line ) );
        CHECK( strstr( line, "backend=unknown" ) != NULL );
        CHECK( strstr( line, "step=0/3" ) != NULL );

        // a refused step is named in the line, so a match that kept its detail has a reason
        Machine refused;
        refused.steady( 6000, 2.0, 0.6 );
        refused.governor.describe( line, sizeof( line ) );
        CHECK( strstr( line, "rejected_steps=1" ) != NULL );
}

/* A reset is a new match: the detail goes back to the player's own, a step the last match refused is
 * forgotten with it, and the clock starts again. */
TEST(governor_reset_forgets_the_match)
{
        Machine machine;
        machine.steady( 6000, 2.0, 0.6 );
        CHECK_EQ( machine.governor.ceiling(), 0 );

        machine.governor.reset( "display_reset" );
        CHECK_EQ( machine.governor.step(), 0 );
        CHECK_EQ( machine.governor.ceiling(), zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP );
        CHECK_EQ( machine.governor.rejected_steps(), 0u );
        CHECK_NEAR( machine.governor.model_area_scale(), 1.0, 1e-9 );
        CHECK_NEAR( machine.governor.clock_ms(), 0.0, 1e-9 );
        CHECK_NEAR( machine.governor.smoothed_pass_ms(), 0.0, 1e-9 );
        CHECK_STR( machine.governor.trigger(), "display_reset" );
        CHECK_STR( machine.governor.trial(), "none" );

        // and the new match is judged on its own evidence, not the last one's
        machine.pictures( 300, 2.0, 0.5, 1.0, 0.6 );
        CHECK_EQ( machine.governor.step(), 2 );
}

/* A crowd the picture is comfortable with is what the machine carries, so it costs nothing: detail taken
        * away for a load that was never there is detail the player lost for nothing.  The capacity is learned
        * from the pictures that had a quarter of the slot spare, and it is learned per step - a coarser step
        * carries more objects, which is the whole point of taking it. */
TEST(governor_learns_the_crowd_the_picture_carries)
{
        Machine machine;
        machine.steady( 1200, 1.0, 0.35, 60 );          // twenty seconds with sixty objects, room to spare
        CHECK_NEAR( machine.governor.crowd_capacity(), 60.0, 0.5 );
        CHECK( !machine.governor.crowded() );

        machine.steady( 1200, 1.0, 0.35, 400 );         // the crowd multiplies and the picture is still fine
        CHECK_NEAR( machine.governor.crowd_capacity(), 400.0, 5.0 );
        CHECK_EQ( machine.governor.step(), 0 );            // and nothing was taken away for it
}

/* A crowd past the capacity with the slot nearly spent is a miss that has not happened yet, and it is answered
        * in two pictures instead of the third of a second the frame time would take - before the stutter.  The
        * picture in this test never misses its slot once. */
TEST(governor_steps_down_before_the_crowd_misses_the_slot)
{
        Machine machine;
        machine.steady( 1200, 1.0, 0.35, 60 );          // the capacity: sixty objects with room to spare
        int stepped_at = -1;
        for (int i = 0; i < 40; ++i)
        {
                machine.steady( 1, 1.0, 0.90, 400 );    // 90% of the slot in the pass, on time, four times the crowd
                if (stepped_at < 0 && machine.governor.step() > 0)
                        stepped_at = i;
        }
        CHECK_EQ( machine.governor.step(), 1 );
        CHECK( stepped_at > 0 && stepped_at <= 20 );    // within a third of a second, not after a third of misses
        CHECK( machine.governor.smoothed_interval_ms() <= BUDGET * 1.05 ); // and the slot was never missed

        // the frame-time rule alone is still waiting at this point: it needs a third of a second of misses
        zh_adaptive_detail::AdaptiveDetailGovernor without;
        for (int i = 0; i < 40; ++i)
                without.note_picture( BUDGET * 0.90, BUDGET * 1.0, BUDGET );
        CHECK_EQ( without.step(), 0 );
}

/* A battle that is still that big is not a machine that has recovered: the picture is comfortable at the
        * step the ladder took *because* it took it, and the way up asks whether the finer step would carry the
        * same crowd.  It would not, so the detail stays where it was put for as long as the battle lasts. */
TEST(governor_does_not_come_back_while_the_crowd_is_still_heavy)
{
        Machine machine;
        machine.steady( 1200, 1.0, 0.35, 60 );
        machine.steady( 40, 1.0, 0.90, 400 );
        CHECK_EQ( machine.governor.step(), 1 );
        machine.steady( 2400, 0.95, 0.35, 400 );        // forty seconds on time at this step, crowd unchanged
        CHECK_EQ( machine.governor.step(), 1 );
        CHECK( !machine.governor.crowded() );              // this step carries it: the crowd is not what holds the detail
        CHECK( machine.governor.crowd_capacity( 1 ) > machine.governor.crowd_capacity( 0 ) );  // and it carries more than the finer one
}

/* And when the crowd thins back to what the machine carried at the player's own detail, the detail comes back
        * the normal way: the long dwell, then the step. */
TEST(governor_comes_back_when_the_crowd_thins)
{
        Machine machine;
        machine.steady( 1200, 1.0, 0.35, 60 );
        machine.steady( 40, 1.0, 0.90, 400 );
        CHECK_EQ( machine.governor.step(), 1 );
        machine.steady( 2400, 0.95, 0.35, 400 );
        CHECK_EQ( machine.governor.step(), 1 );

        machine.steady( 60, 0.95, 0.35, 40 );           // one second of a thin crowd: not yet
        CHECK_EQ( machine.governor.step(), 1 );
        machine.steady( 300, 0.95, 0.35, 40 );          // five seconds: the long dwell has been earned
        CHECK_EQ( machine.governor.step(), 0 );
}

/* A run whose scene says nothing about the crowd is the run this ladder was before the crowd existed: the
        * frame-time rules and no others.  -1 is 'unknown', and a step nothing was ever learned at never blocks
        * the way back up. */
TEST(governor_ignores_an_unknown_crowd)
{
        Machine unknown;
        for (int i = 0; i < 1200; ++i)
        {
                unknown.governor.note_crowd( -1 );
                unknown.governor.note_picture( BUDGET * 0.35, BUDGET * 1.0, BUDGET );
        }
        CHECK_NEAR( unknown.governor.crowd_capacity(), 0.0, 1e-9 );
        CHECK( !unknown.governor.crowded() );

        // a load that has to be answered still is, exactly as it was before there was a crowd to ask about
        unknown.pictures( 600, 2.0, 0.5, 1.0, 0.6 );
        CHECK( unknown.governor.step() > 0 );
        unknown.steady( 1200, 1.0, 0.3 );
        CHECK_EQ( unknown.governor.step(), 0 );
}


/* The crowd's step names itself in the log line, so a report of a match says which of the two measures
 * moved the detail: a missed slot or a crowd the machine had not carried at that step. */
TEST(governor_names_a_crowd_step_in_the_log)
{
        Machine machine;
        machine.steady( 1200, 1.0, 0.35, 60 );
        machine.steady( 40, 1.0, 0.90, 400 );
        CHECK_EQ( machine.governor.step(), 1 );
        CHECK_STR( machine.governor.trigger(), "crowd_pressed" );

        char line[ 512 ];
        machine.governor.describe( line, sizeof( line ) );
        CHECK( strstr( line, "reason=crowd_pressed" ) != NULL );
        CHECK( strstr( line, "crowd=" ) != NULL );

        // and a run with no scene says nothing about a crowd at all, exactly as it logged before there was one
        Machine quiet;
        quiet.steady( 600, 2.0, 0.6 );
        quiet.governor.describe( line, sizeof( line ) );
        CHECK( strstr( line, "crowd=" ) == NULL );
}

/* A paused picture is not evidence of a capacity either: the timers the crowd is learned and acted on are
 * cleared with the rest of them, so time spent paused can neither teach a capacity nor earn a step. */
TEST(governor_learns_no_capacity_while_paused)
{
        Machine machine;
        for ( int i = 0; i < 1200; ++i )
        {
                machine.governor.note_crowd( 60 );
                machine.governor.suspend( "paused" );
                machine.governor.note_picture( BUDGET * 0.35, BUDGET * 1.0, BUDGET );
        }
        CHECK_NEAR( machine.governor.crowd_capacity(), 0.0, 1e-9 );
        CHECK_EQ( machine.governor.step(), 0 );
}

/* The dwells are durations a player feels, so they are counted in the time the pictures took: a run at
 * twice the rate of the cap reaches the three and a half seconds a step back needs in three and a half
 * seconds, where a budget-counted timer would have given the detail back after one and three quarters. */
TEST(governor_counts_a_dwell_in_the_time_the_pictures_took)
{
        Machine machine;
        machine.pictures( 60, 2.0, 0.5, 1.0, 0.6 );
        CHECK_EQ( machine.governor.step(), 1 );

        // two pictures a slot, a third of the pass in use: comfortable, so the way up is earned by waiting
        int returned_at = -1;
        for ( int i = 1; i <= 600 && returned_at < 0; ++i )
        {
                machine.governor.note_picture( BUDGET * 0.3, BUDGET * 0.5, BUDGET );
                if ( machine.governor.step() == 0 )
                        returned_at = i;
        }
        // 3500 ms of eight-and-a-third-millisecond pictures is 420, and the 210 a nominal slot would count
        // is the old behaviour this test exists to refuse
        CHECK( returned_at > 380 && returned_at <= 440 );
        CHECK_NEAR( machine.governor.elapsed_ms(), BUDGET * 0.5, 1e-9 );
}

/* The switch is the whole of the safe disable: ZH_ADAPTIVE_DETAIL=0, or the older ZH_DETAIL_SCALE=0,
 * restores "the player decides"; anything else - including nothing at all - leaves the ladder on. */
TEST(governor_switch_restores_the_players_choice)
{
        CHECK( AdaptiveDetail_EnabledForEnvironment( NULL, NULL ) );
        CHECK( AdaptiveDetail_EnabledForEnvironment( "1", NULL ) );
        CHECK( !AdaptiveDetail_EnabledForEnvironment( "0", NULL ) );
        CHECK( !AdaptiveDetail_EnabledForEnvironment( NULL, "0" ) );
        CHECK( !AdaptiveDetail_EnabledForEnvironment( "0", "1" ) );     // the older name still switches it off
        CHECK( AdaptiveDetail_EnabledForEnvironment( "off", NULL ) );   // only "0" is the switch
}

/* The same pictures give the same decisions every time: no hidden global state, no clock, no device.  That
 * is what lets this run as a host test at all, and what makes a report reproducible from a log. */
TEST(governor_is_deterministic)
{
        Machine a;
        Machine b;
        for ( int i = 0; i < 2000; ++i )
        {
                const double interval = ( i % 700 < 300 ) ? 2.4 : 1.0;
                a.governor.note_picture( BUDGET * interval * 0.6, BUDGET * interval, BUDGET );
                b.governor.note_picture( BUDGET * interval * 0.6, BUDGET * interval, BUDGET );
                CHECK_EQ( a.governor.step(), b.governor.step() );
        }
        CHECK_STR( a.governor.trigger(), b.governor.trigger() );
        CHECK_EQ( a.governor.ceiling(), b.governor.ceiling() );
        CHECK_NEAR( a.governor.model_area_scale(), b.governor.model_area_scale(), 1e-12 );
}
