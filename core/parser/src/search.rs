//! Best-first search over lexical readings. Reuse the tokenization, enforce
//! choices by position, and retain every reading that made a valid expression.
use crate::{*,words::{Sentence,Term}};
use std::collections::{BTreeMap,BTreeSet};
use super::grammar::{Reader,WordAt};

pub(crate) type Result<T>=std::result::Result<T,ParseError>;

impl Parser{
    pub fn parse(&self,q:&Query)->Result<Parsed>{
        let tokens=match self.tokens(q){
            Err(e) if e.reason==Reason::InvalidNumber=>{
                if let Some(prefix)=(Span{start:0,end:e.span.start}).text(&q.text){
                    let mut before=q.clone();
                    before.text=prefix.to_owned();
                    if let Ok(part)=self.tokens(&before)&&let Err(first)=self.prepare(&before,&part,false)&&first.reason==Reason::UnknownWord{return Err(first)}
                }
                return Err(e)
            }
            other=>other?
        };
        let large=ParseError{span:Span{start:0,end:q.text.encode_utf16().count()},reason:Reason::TooComplex};
        if let Some(last)=tokens.last()&&matches!(last.text.as_str(),"+"|"-"|"*"|"^")&&tokens.len()>1&&let Ok(_)=self.prepare(q,&tokens,false){return Err(ParseError{reason:Reason::Incomplete,span:last.span})}
        let split=self.split(&tokens);
        if split.len()>1_000{return Err(large)}
        let sentence=self.prepare(q,&split,false)?;
        let first=self.search(q,&sentence,large);
        if first.is_err()&&sentence.terms.len()<split.len()
            &&let Ok(short)=self.prepare(q,&split,true)
            &&let Ok(parsed)=self.search(q,&short,large){return Ok(parsed)}
        first.map_err(|mut e|{
            if matches!(e.reason,Reason::MissingOperator|Reason::Incomplete)&&let Some(token)=tokens.iter().find(|t|if e.reason==Reason::Incomplete{t.span.end==e.span.end}else{t.span.start==e.span.start})&&e.span.start<=token.span.start&&e.span.end>=token.span.end&&e.reason!=Reason::UnknownWord{e.span=token.span}
            e
        })
    }

    fn search(&self,q:&Query,s:&Sentence,large:ParseError)->Result<Parsed>{
        let mut best:Option<(i32,Parsed)>=None;
        let mut menus=BTreeMap::<Span,BTreeSet<Reading>>::new();
        let mut first_error=None;
        let mut selected=Vec::new();
        let mut variants=Vec::new();
        for (i,t) in s.terms.iter().enumerate(){
            selected.push(t.picked(q).unwrap_or_default());
            if t.options.len()>1{variants.push(i)}
        }
        let limit=(20_000usize/s.terms.len().max(1)).min(512);
        let mut positions=vec![0usize;variants.len()];
        for _ in 0..limit{
            let mut words=Vec::with_capacity(s.terms.len());
            let mut choices=BTreeMap::new();
            let mut languages=BTreeSet::new();
            let mut cost=0i32;
            let mut forced=true;
            let mut skipped=false;
            for (t,&index) in s.terms.iter().zip(&selected){
                let a=t.options.get(index).ok_or(large)?;
                let picked=t.picked(q);
                if let Some(chosen)=picked{
                    forced&=chosen==index;
                    languages.extend(a.languages.iter().cloned());
                }else{
                    cost=cost.saturating_add(a.cost);
                    if t.languages.len()==1||t.languages.len()<s.language_count&&t.options.len()==1{
                        languages.extend(t.languages.iter().cloned());
                    }
                }
                if a.has(|role|matches!(role,Production::Ignore)){
                    skipped=true;
                    continue
                }
                if let Some(reading)=&a.reading&&t.options.len()>1{
                    choices.insert(t.token.span,reading.clone());
                }
                words.push(WordAt{token:&t.token,alt:a,space:t.token.space||skipped});
                skipped=false;
            }
            let mut reader=Reader::new(self,q,words);
            match reader.finish(){
                Ok((tree,penalty,angles))=>{
                    cost=cost.saturating_add(penalty);
                    for (span,r) in &choices{menus.entry(*span).or_default().insert(r.clone());}
                    if forced&&best.as_ref().is_none_or(|(prior,_)|cost<*prior){
                        let mut ambiguous_words=angles;
                        for (span,reading) in choices{
                            let options=s.terms.iter().find(|t|t.token.span==span).map(Term::options).unwrap_or_default();
                            if options.len()>1{ambiguous_words.push(AmbiguousWord{span,selected:reading,options})}
                        }
                        best=Some((cost,Parsed{tree,ambiguous_words,languages}))
                    }
                }
                Err(e)=>if forced&&first_error.is_none(){first_error=Some(e)}
            }
            if !increment(s,&variants,&mut positions,&mut selected,q){break}
        }
        let (_,mut parsed)=best.ok_or_else(||first_error.unwrap_or(large))?;
        for word in &mut parsed.ambiguous_words{
            if let Some(alive)=menus.get(&word.span){word.options.retain(|r|alive.contains(r))}
        }
        parsed.ambiguous_words.retain(|w|w.options.len()>1);
        parsed.ambiguous_words.sort_by_key(|word|word.span);
        Ok(parsed)
    }
}
impl Term{
    fn picked(&self,q:&Query)->Option<usize>{
        let wanted=&q.choices.iter().find(|c|c.span==self.token.span)?.reading;
        self.options.iter().position(|a|a.reading.as_ref()==Some(wanted))
    }
    fn options(&self)->Vec<Reading>{
        let mut list=Vec::new();
        for option in &self.options{
            if let Some(r)=&option.reading&&!list.contains(r){list.push(r.clone())}
        }
        list
    }
}
fn increment(s:&Sentence,variants:&[usize],positions:&mut[usize],selected:&mut[usize],q:&Query)->bool{
    for (index,position) in variants.iter().zip(positions).rev(){
        let (Some(t),Some(slot))=(s.terms.get(*index),selected.get_mut(*index))else{return false};
        let start=t.picked(q).unwrap_or_default();
        *position=position.saturating_add(1);
        if *position<t.options.len(){
            *slot=if *position<=start{position.saturating_sub(1)}else{*position};
            return true
        }
        *position=0;
        *slot=start;
    }
    false
}
