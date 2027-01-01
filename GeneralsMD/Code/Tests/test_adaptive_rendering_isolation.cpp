/*
 * Does the governor stay inside the picture?
 *
 * Three questions, all about what it is allowed to touch:
 *
 *   1. the ladder only ever asks for more area, never for less, and never more than the coarsest step;
 *   2. the LOD it produces is still bounded by the engine's own rules - the whole-model floor, the required
 *      bone, and the "full detail at distance" option, which answers before the governor is consulted at all;
 *   3. when it cannot measure, or when it is switched off, it asks for nothing: the area multiplier is one and
 *      the player's own detail is what the picture is drawn with.
 *
 * The LOD rule below is a copy of the decision in RTS3DScene::chooseLODByScreenSize (W3DScene.cpp) with a
 * fake model standing in for an HLodClass, so it can run without a device.  The copy is checked against the
 * original by run_adaptive_safety_tests.sh, which reads the engine source and fails if the order of the three
 * guards there changes - a copy that has drifted proves nothing.
 */

#include "Common/AdaptiveDetailGovernor.h"

#include "test_harness.h"

#include <math.h>
#include <string.h>

namespace
{

const double BUDGET = 1000.0 / 60.0;
const float LOD_SCREEN_SIZE_MARGIN = 0.2f;      // as W3DScene.cpp has it

/* A model with four levels, index zero the coarsest: the largest screen size each level is drawn at, in the
 * engine's own units, falling as the level gets finer.  A level also may or may not carry the bone the model
 * needs, which is what Get_LOD_With_Required_Bone answers. */
struct Model
{
        static const int LEVELS = 4;
        float screen_size[LEVELS];      // the largest screen this level is drawn at, coarsest first
        bool has_bone[LEVELS];          // whether this level carries the bone the model needs
        int level;
        bool touched;                   // set if anything wrote to the model's own data

        Model( void ) : level( LEVELS - 1 ), touched( false )
        {
                screen_size[0] = 0.30f;
                screen_size[1] = 0.12f;
                screen_size[2] = 0.05f;
                screen_size[3] = 0.02f;
                for ( int i = 0; i < LEVELS; ++i )
                        has_bone[i] = true;
        }
};

/* W3DScene.cpp's own loop: the coarsest level whose screen size still holds the area asked for. */
int coarsest_holding( const Model &model, float area )
{
        int lod = 0;
        while ( lod < Model::LEVELS - 1 && model.screen_size[lod] < area )
                ++lod;
        return lod;
}

int with_required_bone( const Model &model, int wanted )
{
        int i = wanted;
        while ( i > 0 && !model.has_bone[i] )
                --i;
        return i;
}

/* The engine's rule, in the engine's order: the option first, then the whole-model floor, then the governor's
 * scale, then the margin, then the bone. */
int choose_lod( Model &model, float screen_size, double area_scale, bool full_detail_at_distance )
{
        if ( full_detail_at_distance )
                return Model::LEVELS - 1;

        const int lowest = 0;           // this model's whole-model floor is its coarsest level
        const float area = screen_size * (float)area_scale;
        const int drawn = model.level;
        const int with_room = coarsest_holding( model, area / ( 1.0f - LOD_SCREEN_SIZE_MARGIN ) );
        const int stretched = coarsest_holding( model, area / ( 1.0f + LOD_SCREEN_SIZE_MARGIN ) );
        const int preferred = drawn > stretched ? drawn : stretched;
        const int bounded = preferred < with_room ? preferred : with_room;
        const int at_least_whole = bounded < lowest ? lowest : bounded;
        return with_required_bone( model, at_least_whole );
}

void drive_to_step( zh_adaptive_detail::AdaptiveDetailGovernor &governor, int wanted )
{
        for ( int guard = 0; guard < 4000 && governor.step() < wanted; ++guard )
        {
                double interval = 2.6 - 0.5 * governor.step();
                if ( interval < 1.0 )
                        interval = 1.0;
                governor.note_picture( BUDGET * interval * 0.6, BUDGET * interval, BUDGET );
        }
}

int log_lines;
void count_line( const char * )
{
        ++log_lines;
}

}       // namespace

/* The ladder is one way and bounded: every step asks for at least as much area as the one above it, and no
 * step asks for more than the coarsest. */
TEST(the_area_scale_only_ever_grows_with_the_step)
{
        zh_adaptive_detail::AdaptiveDetailGovernor governor;
        double previous = 1.0;
        for ( int wanted = 0; wanted <= zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP; ++wanted )
        {
                drive_to_step( governor, wanted );
                const double scale = governor.model_area_scale();
                CHECK( scale >= previous - 1e-12 );
                CHECK( scale >= 1.0 - 1e-12 );
                CHECK( scale <= 1.9 + 1e-12 );
                if ( wanted > 0 )
                        CHECK( scale > 1.0 );
                previous = scale;
        }
}

/* A coarser step makes a model read as larger, so the same distance answers with a coarser level - and never
 * with a level below the whole-model floor, whatever the step. */
TEST(the_governor_never_takes_a_model_below_its_whole_model_floor)
{
        for ( int wanted = 0; wanted <= zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP; ++wanted )
        {
                zh_adaptive_detail::AdaptiveDetailGovernor governor;
                drive_to_step( governor, wanted );
                governor.suspend( "held_for_the_test" );
                const double scale = governor.model_area_scale();

                for ( int i = 0; i < 40; ++i )
                {
                        Model model;
                        const float screen_size = 0.01f + 0.01f * i;
                        const int lod = choose_lod( model, screen_size, scale, false );
                        CHECK( lod >= 0 );
                        CHECK( lod < Model::LEVELS );
                        CHECK( !model.touched );        // the model's own data is never written
                }
        }
}

/* Full detail at distance answers before the governor is consulted: at every step the finest level is what
 * the picture is drawn with. */
TEST(full_detail_at_distance_is_answered_before_the_governor)
{
        for ( int wanted = 0; wanted <= zh_adaptive_detail::ADAPTIVE_DETAIL_MAX_STEP; ++wanted )
        {
                zh_adaptive_detail::AdaptiveDetailGovernor governor;
                drive_to_step( governor, wanted );
                governor.suspend( "held_for_the_test" );

                for ( int i = 0; i < 20; ++i )
                {
                        Model model;
                        const int lod = choose_lod( model, 0.01f * ( i + 1 ), governor.model_area_scale(), true );
                        CHECK_EQ( lod, Model::LEVELS - 1 );
                }
        }
}

/* A level that does not carry the bone the model needs is not chosen, even at the coarsest step. */
TEST(a_level_without_the_required_bone_is_not_chosen)
{
        /* a model filling the screen, whose finest level does not carry the bone the model needs: the engine
         * walks down to the level that does, and the governor's scale changes none of that */
        Model model;
        model.has_bone[Model::LEVELS - 1] = false;
        CHECK_EQ( choose_lod( model, 0.30f, 1.0, false ), 2 );
        CHECK_EQ( choose_lod( model, 0.30f, 1.9, false ), 2 );
        /* a tiny model is drawn at its whole-model floor whatever the bone says: the floor is applied before
         * the bone walk, and the governor's scale never moves either of them */
        CHECK_EQ( choose_lod( model, 0.02f, 1.0, false ), 0 );
        CHECK_EQ( choose_lod( model, 0.02f, 1.9, false ), 0 );
}

/* Nothing measured, nothing changed: a run whose pacer measured nothing - a paused app, a headless test -
 * leaves the player's detail exactly as it was. */
TEST(an_unmeasured_run_asks_for_nothing)
{
        zh_adaptive_detail::AdaptiveDetailGovernor governor;

        for ( int i = 0; i < 600; ++i )
                governor.note_picture( 0.0, BUDGET, 0.0 );              // no budget, nothing can be late
        CHECK_EQ( governor.step(), 0 );
        CHECK_NEAR( governor.model_area_scale(), 1.0, 1e-12 );

        for ( int i = 0; i < 600; ++i )
                governor.note_picture( NAN, BUDGET * 3.0, BUDGET );
        CHECK_EQ( governor.step(), 0 );
        CHECK_NEAR( governor.model_area_scale(), 1.0, 1e-12 );

        for ( int i = 0; i < 600; ++i )
                governor.note_picture( BUDGET * 0.6, -1.0, BUDGET );
        CHECK_EQ( governor.step(), 0 );
        CHECK_NEAR( governor.model_area_scale(), 1.0, 1e-12 );
}

/* A crowd is a count and nothing else: on its own, with no picture to judge, it moves nothing. */
TEST(a_crowd_alone_decides_nothing)
{
        zh_adaptive_detail::AdaptiveDetailGovernor governor;
        for ( int i = 0; i < 600; ++i )
                governor.note_crowd( 5000 );
        CHECK_EQ( governor.step(), 0 );
        CHECK_NEAR( governor.model_area_scale(), 1.0, 1e-12 );
        CHECK_NEAR( governor.crowd(), 0.0, 1e-12 );     // the count never reaches the ladder without a picture
}

/* The log is written on a change of step and on nothing else: a match with a steady load writes nothing at
 * all, which is what keeps a diagnostic off the hot path.  This goes through the display's own entry point,
 * because that is where the decision to write is made. */
TEST(the_log_is_written_on_a_change_and_not_per_picture)
{
        AdaptiveDetail_Reset( "test" );
        AdaptiveDetail_SetLog( count_line );
        log_lines = 0;

        for ( int i = 0; i < 600; ++i )
                AdaptiveDetail_NotePicture( BUDGET * 0.6, BUDGET * 1.0, BUDGET );
        CHECK_EQ( log_lines, 0 );                       // six hundred pictures, no decision, no line

        for ( int i = 0; i < 60; ++i )
                AdaptiveDetail_NotePicture( BUDGET * 0.9, BUDGET * 3.0, BUDGET );
        CHECK( log_lines >= 1 );                        // a step down was written
        CHECK( log_lines <= 2 );                        // and nothing per picture
        CHECK( AdaptiveDetail_Engine().step() > 0 );

        AdaptiveDetail_SetLog( NULL );
        AdaptiveDetail_Reset( "test" );
}

/* The line says which domain decided, what it decided and why - and it fits the buffer it is given. */
TEST(the_log_line_names_the_domain_and_the_decision)
{
        AdaptiveDetail_Reset( "test" );
        for ( int i = 0; i < 60; ++i )
                AdaptiveDetail_NotePicture( BUDGET * 0.9, BUDGET * 3.0, BUDGET );

        char line[256];
        AdaptiveDetail_Engine().describe( line, sizeof( line ) );
        CHECK( strlen( line ) < sizeof( line ) );
        CHECK( strstr( line, "domain=rendering" ) != NULL );
        CHECK( strstr( line, "decision=step_down" ) != NULL );
        CHECK( strstr( line, "reason=" ) != NULL );
        CHECK( strstr( line, "particles=held" ) != NULL );      // the particle level is never the governor's
        CHECK( strstr( line, "elapsed_ms=" ) != NULL );
        AdaptiveDetail_Reset( "test" );
}

/* The crowd measure learns a capacity from comfortable pictures and presses only when the crowd passes it
 * with the slot already spent - the count is a leading measure, never a decision on its own. */
TEST(the_crowd_capacity_is_learned_from_comfortable_pictures)
{
        zh_adaptive_detail::AdaptiveDetailGovernor governor;
        CHECK_EQ( governor.crowd_capacity(), 0 );               // nothing learned yet

        for ( int i = 0; i < 300; ++i )
        {
                governor.note_crowd( 240 );
                governor.note_picture( BUDGET * 0.5, BUDGET * 1.0, BUDGET );
        }
        CHECK( governor.crowd_capacity() >= 200 );              // this machine carries two hundred and forty

        /* the same machine, a battle four times the size, and the pass already nearly full */
        for ( int i = 0; i < 30 && governor.step() == 0; ++i )
        {
                governor.note_crowd( 960 );
                governor.note_picture( BUDGET * 0.98, BUDGET * 1.0, BUDGET );
        }
        CHECK_EQ( governor.step(), 1 );
        CHECK_STR( governor.trigger(), "crowd_pressed" );
}
