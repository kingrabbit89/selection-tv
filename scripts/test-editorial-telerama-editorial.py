#!/usr/bin/env python3
import datetime as dt
import importlib.util
from pathlib import Path
import unittest

spec=importlib.util.spec_from_file_location('telerama_editorial',Path(__file__).with_name('editorial-telerama-editorial.py'))
module=importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


def chars(text,x=24,top=100,size=8,bold=False,icon=False):
    font='Test+TeleramaIconsPrint-Regular' if icon else 'Test+Graphik-Bold' if bold else 'Test+Graphik-Regular'
    return [{'text':c,'x0':x+i*size/2,'x1':x+(i+1)*size/2,'top':top,'bottom':top+size,
             'size':size,'fontname':font,'upright':True,'matrix':(1,0,0,1,x+i*size/2,770-top)} for i,c in enumerate(text)]


def review(mark='u',title='A film',x=24,top=100,time='21.00'):
    return chars(mark,x,top,icon=True)+chars(time+' Arte Film',x+10,top)+chars(title,x,top+14,size=11,bold=True)


class EditorialTests(unittest.TestCase):
    def test_native_marks_keep_low_appreciations_and_never_become_external_scores(self):
        for glyph,label,count in [('r','Hélas',None),('t','Bof',1),('y','Bien',2),('u','Très bien',3),('i','Bravo',4)]:
            rows,rejected=module.page_reviews(review(glyph),dt.date(2026,10,10),99,592)
            self.assertEqual(rejected,[])
            self.assertEqual(rows[0]['native_rating'],{'glyph_code':glyph,'label':label,'t_count':count})
            self.assertIsNone(rows[0]['review_summary'])
            self.assertFalse(rows[0]['summary_reviewed'])
            self.assertNotIn('imdb',rows[0])

    def test_side_by_side_headers_and_titles_stay_separate(self):
        data=review('y','Left',x=24)+review('i','Right',x=340)
        rows,rejected=module.page_reviews(data,dt.date(2026,10,10),99,592)
        self.assertEqual([r['title'] for r in rows],['Left','Right'])
        self.assertEqual([r['native_rating']['label'] for r in rows],['Bien','Bravo'])
        self.assertEqual(rejected,[])

    def test_previous_header_above_does_not_clip_a_later_heading(self):
        data=review('y','Previous',x=104,top=100)+review('t','Chine Russie et Cie',x=24,top=475)+review('t','Another',x=340,top=475)
        rows,_=module.page_reviews(data,dt.date(2026,10,10),116,592)
        self.assertEqual(rows[1]['title'],'Chine Russie et Cie')

    def test_text_after_a_wide_gap_on_the_header_line_does_not_hide_the_review(self):
        # S45: a caption or the credits of the next column sat on the header baseline.
        data=review('u','Julian',x=181,time='22.30')+chars('I. Carré et Agnès',x=330,top=100)
        rows,rejected=module.page_reviews(data,dt.date(2026,11,3),117,592)
        self.assertEqual(rejected,[])
        self.assertEqual([(r['title'],r['start'],r['channel_printed']) for r in rows],[('Julian','22:30','Arte')])

    def test_unrated_neighbour_review_does_not_join_header_or_title(self):
        # S45: a split-opinion review has no mark, so it sets no column boundary.
        data=review('t','Trois Pères et un bébé',x=21,time='22.40')
        for top,size in [(114,11),(118,19)]:
            neighbour=chars('23.35 Arte Film',x=181,top=100)+chars('La Chimère',x=181,top=top,size=size,bold=True)
            rows,_=module.page_reviews(data+neighbour,dt.date(2026,11,4),123,592)
            self.assertEqual([(r['title'],r['channel_printed']) for r in rows],[('Trois Pères et un bébé','Arte')])

    def test_two_line_title_keeps_its_second_line(self):
        data=review('u','Résistance en lumière :',x=24)+chars('l’engagement',x=24,top=126,size=11,bold=True)
        rows,_=module.page_reviews(data,dt.date(2026,11,5),129,592)
        self.assertEqual(rows[0]['title'],'Résistance en lumière : l’engagement')

    def test_after_midnight_keeps_printed_day_and_next_civil_day(self):
        rows,_=module.page_reviews(review(time='0.20'),dt.date(2026,10,10),99,592)
        self.assertEqual(rows[0]['date'],'2026-10-11')
        self.assertEqual(rows[0]['grid_date'],'2026-10-10')
        self.assertEqual(rows[0]['start'],'00:20')
        self.assertIsNone(rows[0]['checked_at'])

    def test_legend_and_ordinary_letters_cannot_create_a_review(self):
        data=chars('u',icon=True,top=743,size=6.8)+chars('21.00 Arte Film',x=34,top=743,size=6.8)
        data+=chars('u',top=100)+chars('21.00 Arte Film',x=34,top=100)
        self.assertEqual(module.header_candidates(data),[])

    def test_unreadable_title_is_rejected_without_copying_body(self):
        data=review()[:-len('A film')]+chars('Article body must never be exported',top=118)
        rows,rejected=module.page_reviews(data,dt.date(2026,10,10),99,592)
        self.assertEqual(rows,[])
        self.assertEqual(rejected[0]['reason'],'unreadable_review_title')

    def test_invalid_times_and_unknown_marks_are_not_reconstructed(self):
        for data in [review(time='25.00'),review(time='21.99'),review(mark='z')]:
            self.assertEqual(module.header_candidates(data),[])

    def test_entertainment_and_short_documentary_headers_are_daily_reviews(self):
        # S44: « 21.00 Téva Divertissement » and « 20.50 Ciné+ Festival Doc » were missed.
        for kind in ['Divertissement','Doc']:
            data=chars('u',24,100,icon=True)+chars('21.00 Téva '+kind,34,100)+chars('A show',24,114,size=11,bold=True)
            rows,_=module.page_reviews(data,dt.date(2026,10,24),99,592)
            self.assertEqual([(r['channel_printed'],r['programme_kind']) for r in rows],[('Téva',kind)])
        data=chars('u',24,100,icon=True)+chars('21.00 Canal+ Docs Documentaire',34,100)+chars('A film',24,114,size=11,bold=True)
        rows,_=module.page_reviews(data,dt.date(2026,10,24),99,592)
        self.assertEqual((rows[0]['channel_printed'],rows[0]['programme_kind']),('Canal+ Docs','Documentaire'))


    def test_headers_just_below_the_section_band_are_daily_reviews(self):
        # S48: review headers printed at top 38, under « TNT » (top 13), were missed.
        data=chars('TNT',24,13,size=8.5,bold=True)+review('u','Werther',x=24,top=38,time='0.00')
        rows,_=module.page_reviews(data,dt.date(2026,11,21),100,592)
        self.assertEqual([r['title'] for r in rows],['Werther'])
        self.assertEqual(module.page_band(data),'TNT')
        self.assertEqual(module.page_band(data+chars('u 21.00 Arte Film',300,38)),'TNT')

    def test_superscript_channel_and_reality_tv_headers_are_daily_reviews(self):
        # S48: « 21.00 13ème Rue Série » (superscript at 6.7 pt) and « Télé-réalité » were missed.
        data=chars('t',24,100,icon=True)+chars('21.00 13',34,100)+chars('ème',66,98.6,size=6.7)+chars('Rue Série',80,100)
        data+=chars('Nuits blanches',24,114,size=11,bold=True)
        data+=chars('r',300,100,icon=True)+chars('21.10 RMC Life Télé-réalité',310,100)+chars('Shopping',300,114,size=11,bold=True)
        rows,_=module.page_reviews(data,dt.date(2026,11,22),107,592)
        self.assertEqual(sorted((r['channel'],r['programme_kind']) for r in rows),[('13e Rue','Série'),('RMC Life','Télé-réalité')])
    def test_humour_musical_and_game_headers_are_daily_reviews(self):
        # S49: « 21.10 M6 Humour », « 21.00 France 4 Comédie musicale » and « 21.10 Canal+ Jeu » were missed.
        for channel,kind in [('M6','Humour'),('France 4','Comédie musicale'),('Canal+','Jeu'),('Paris Première','Seule-en-scène')]:
            data=chars('u',24,100,icon=True)+chars('21.10 '+channel+' '+kind,34,100)+chars('A show',24,114,size=11,bold=True)
            rows,_=module.page_reviews(data,dt.date(2026,11,28),110,592)
            self.assertEqual([(r['channel_printed'],r['programme_kind']) for r in rows],[(channel,kind)])
    def test_dance_and_close_kinds_are_daily_reviews(self):
        # S52: « 21.05 France 5 Danse » (La Dame aux camélias) was missed.
        for channel,kind in [('France 5','Danse'),('Arte','Ballet'),('France 3','Cirque'),('France 4','Court métrage')]:
            data=chars('u',24,100,icon=True)+chars('21.05 '+channel+' '+kind,34,100)+chars('A show',24,114,size=11,bold=True)
            rows,_=module.page_reviews(data,dt.date(2026,12,24),119,592)
            self.assertEqual([(r['channel_printed'],r['programme_kind']) for r in rows],[(channel,kind)])

if __name__=='__main__':
    unittest.main()
