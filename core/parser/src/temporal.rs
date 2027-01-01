//! Civil dates are resolved against the supplied instant and zone.
use crate::{*,algebra::*,grammar::Reader,clock::clock,search::Result};
use Production::*;
use jiff::civil::DateTime;

impl Reader<'_>{
    pub fn home(&self)->NamedZone{self.parser.data.zones.name_of(&self.query.zone)}
    pub fn now_at(&self,zone:&NamedZone)->Result<DateTime>{
        let tz=self.query.zones.resolve(&zone.id).ok_or_else(||self.failure(Reason::InvalidNumber))?;
        let now=self.query.now.to_zoned(tz).datetime();
        Ok(now.date().at(now.hour(),now.minute(),0,0))
    }
    fn reference(&self,span:Span,day:bool)->Result<Value>{
        let home=self.home();
        let now=self.now_at(&home)?;
        if day{return Ok(Value::new(Expr::Date(now.date()),span,Shape::of(Kind::Date)))}
        Ok(Value::new(Expr::Moment(now,home),span,Shape::of(Kind::Moment)))
    }
    pub fn temporal(&mut self)->Result<Option<Value>>{
        if !self.default(|p|matches!(p,Calendar)){return Ok(None)}
        let Some(word)=self.word() else{return Ok(None)};
        let start=self.span();
        if self.has(|p|matches!(p,RangeStart)){
            self.step();
            self.range_start=true;let left=self.expression(SUM)?;self.range_start=false;
            if !self.has(|p|matches!(p,RangeMiddle)){return Err(self.failure(Reason::Syntax))}
            self.step();
            let right=self.expression(SUM)?;
            let mut result=self.range(left,right).map_err(|_|incompatible(self.from(start)))?;
            result.node.span=self.from(start);
            return Ok(Some(result))
        }
        if self.has(|p|matches!(p,CurrentMoment)){self.step();return self.reference(start,false).map(Some)}
        if let Some((role,n))=word.alt.roles().find(|(r,_)|matches!(r,RelativeDay|RelativePrefix(_))){
            self.step();
            if let RelativePrefix(after)=role{
                let value=self.expression(SUM)?;
                return self.relative(value,start,after).map(Some)
            }
            let date=self.now_at(&self.home())?.date().checked_add(jiff::Span::new().try_days(n.unwrap_or_default()).map_err(|_|incompatible(start))?).map_err(|_|incompatible(start))?;
            return Ok(Some(Value::new(Expr::Date(date),start,Shape::of(Kind::Date))))
        }
        if let Some(day)=self.calendar()?{return Ok(Some(day))}
        self.clock_value(false)
    }
    pub fn resolve_time(&self,mut value:Value)->Result<Value>{
        if let Expr::Time(time,zone)=&value.node.kind{
            let zone=zone.clone().unwrap_or_else(||self.home());
            let date=self.now_at(&zone)?.date();
            value.node.kind=Expr::Moment(date.to_datetime(*time),zone);
            value.shape.kind=Kind::Moment;
        }
        Ok(value)
    }
    pub fn combine_moment(&self,mut left:Value,mut right:Value)->Result<Value>{
        if right.kind()==Kind::Date{std::mem::swap(&mut left,&mut right)}
        let span=left.span().union(right.span());
        let (Expr::Date(date),Expr::Time(time,zone))=(&left.node.kind,&right.node.kind)else{return Err(incompatible(span))};
        Ok(Value::new(Expr::Moment(date.to_datetime(*time),zone.clone().unwrap_or_else(||self.home())),span,Shape::of(Kind::Moment)))
    }
    pub fn relative(&mut self,value:Value,span:Span,after:bool)->Result<Value>{
        if value.moment(){return Err(incompatible(value.span().union(span)))}let reference=self.reference(span,value.whole_day)?;
        self.moment_operation(if after{Operator::Add}else{Operator::Subtract},reference,value)
    }
    pub fn suffix_time(&mut self,value:Value)->Result<Value>{
        let word=self.word().ok_or_else(||self.failure(Reason::Syntax))?;
        let span=self.span();
        self.step();
        if let Some((RelativeSuffix(after),_))=word.alt.roles().find(|(r,_)|matches!(r,RelativeSuffix(_))){
            return self.relative(value,span,after)
        }
        Ok(value)
    }
    pub fn is_interval(&self,left:&Value)->bool{
        self.has(|p|matches!(p,RangeMiddle))&&(left.moment()||left.plain())&&!self.next_target()
    }
    pub fn range(&mut self,left:Value,right:Value)->Result<Value>{
        let span=left.span().union(right.span());
        if !left.moment()||!right.moment(){return Err(incompatible(span))}
        self.moment_operation(Operator::Subtract,right,left)
    }
    pub fn moment_operation(&mut self,operator:Operator,mut left:Value,mut right:Value)->Result<Value>{
        let span=left.span().union(right.span());
        let duration=self.parser.data.units.get(&self.parser.data.clock).ok_or_else(||incompatible(span))?.dimension.clone();
        if operator==Operator::Add&&right.moment(){std::mem::swap(&mut left,&mut right)}
        let shape=if operator==Operator::Subtract&&left.moment()&&right.moment(){
            if let (Expr::Time(a,None),Expr::Time(b,None))=(&left.node.kind,&right.node.kind){
                if a<b{std::mem::swap(&mut left,&mut right)}
            }else{left=self.resolve_time(left)?;right=self.resolve_time(right)?}
            Shape::quantity(duration)
        }else if matches!(operator,Operator::Add|Operator::Subtract)&&left.moment()&&right.shape.dim==duration{
            left=self.resolve_time(left)?;
            Shape::of(Kind::Moment)
        }else{return Err(incompatible(span))};
        Value::new(Expr::Binary(operator,left.node,right.node),span,shape).sized(left.height.max(right.height),left.weight.saturating_add(right.weight))
    }
}
