use crate::{*,algebra::*,grammar::Reader,search::Result};
use unitcast_number::{integer,One,CheckedDiv};
use Function::*;

impl Reader<'_>{
    fn circular(&self,node:&Node)->bool{
        match node.kind{
            Expr::Constant(c)=>self.parser.data.constants.iter().any(|v|v.constant==c&&v.circular),
            _=>node.parts().iter().any(|p|self.circular(p))
        }
    }
    fn preferred_angle(&self,span:Span,beside:Option<&str>,exclude:Option<&str>,circular:bool)->String{
        let mut ids:Vec<_>=self.parser.data.angles.iter().enumerate().collect();
        let rank=|(i,id):&(usize,&String)|score(Some(*i),self.query.uses(&Reading::Unit(UnitReading::single(id))));
        ids.sort_by(|a,b|rank(b).total_cmp(&rank(a)));
        let options:Vec<_>=ids.iter().map(|(_,id)|Reading::Unit(UnitReading::single(id))).collect();
        let choice=self.query.choices.iter().chain(&self.query.seen).find(|c|c.span==span&&options.contains(&c.reading));
        if let Some(ReadingChoice{reading:Reading::Unit(u),..})=choice&&let Some((id,_))=u.factors.first(){return id.clone()}
        if circular{return self.parser.data.circular.clone()}
        if let Some(id)=beside{return id.into()}
        ids.iter().find(|(_,id)|Some(id.as_str())!=exclude).or_else(||ids.first()).map(|(_,id)|(*id).clone()).unwrap_or_default()
    }
    pub fn open_angle(&mut self,v:&mut Value,span:Span,beside:Option<&str>,exclude:Option<&str>)->Result<()>{
        let id=self.preferred_angle(span,beside,exclude,self.circular(&v.node));
        let mut unit=UnitFactor::new(&id,1,span);
        unit.open=true;
        let old=std::mem::replace(v,Value::number(Fraction::one(),span));
        *v=if old.kind()==Kind::Percent{
            let quantity=self.attach(Value::number(Fraction::one(),span),vec![unit],false,&Fraction::one())?;
            self.binary(Operator::Multiply,old,quantity)?
        }else{self.attach(old,vec![unit],false,&Fraction::one())?};
        self.angle_menu(span,&id);
        Ok(())
    }
    fn angle_menu(&mut self,span:Span,id:&str){
        let options:Vec<_>=self.parser.data.angles.iter().map(|id|Reading::Unit(UnitReading::single(id))).collect();
        if options.len()>1{self.angles.push(AmbiguousWord{span,selected:Reading::Unit(UnitReading::single(id)),options})}
    }
    fn numeric(&mut self,v:&mut Value,circular:bool)->Result<()>{
        if v.kind()!=Kind::Angle&&!v.angle(){return Ok(())}
        let span=v.span();
        self.numeric_node(&mut v.node,circular)?;
        v.shape=Shape::default();v.units.clear();
        if v.weight>=4096{return Err(error(Reason::TooComplex,span))}
        Ok(())
    }
    fn numeric_node(&mut self,node:&mut Box<Node>,circular:bool)->Result<()>{
        let span=node.span;
        match &mut node.kind{
            Expr::Convert(_,_,numeric)=>*numeric=true,
            Expr::Binary(_,l,r)=>{self.numeric_node(l,circular)?;self.numeric_node(r,circular)?}
            Expr::Call(function,_,Some(unit)) if returns_angle(*function)=>{
                let id=self.preferred_angle(unit.span,None,None,circular);
                let mut chosen=unit.clone();chosen.id=id.clone();chosen.open=true;
                self.angle_menu(unit.span,&id);
                let old=std::mem::replace(node,Box::new(Node::number(Fraction::one(),span)));
                **node=Node::new(Expr::Convert(old,Target::Unit(vec![chosen]),true),span)
            }
            _=>{}
        }
        Ok(())
    }
    pub fn adjust_angles(&mut self,operator:Operator,l:&mut Value,r:&mut Value)->Result<()>{
        let add=matches!(operator,Operator::Add|Operator::Subtract);
        if add {
            if (l.kind()==Kind::Angle||l.angle()&&matches!(l.node.kind,Expr::Convert(..)))&&r.plain(){self.numeric(l,self.circular(&r.node))?}
            if (r.kind()==Kind::Angle||r.angle()&&matches!(r.node.kind,Expr::Convert(..)))&&l.plain(){self.numeric(r,self.circular(&l.node))?}
            if l.angle()&&r.plain(){let end=r.span().end;self.open_angle(r,Span{start:end,end},l.units.first().map(|f|f.id.as_str()),None)?}
            if r.angle()&&l.plain(){let end=l.span().end;self.open_angle(l,Span{start:end,end},r.units.first().map(|f|f.id.as_str()),None)?}
        }else{
            let a=l.kind()==Kind::Angle;
            let b=r.kind()==Kind::Angle;
            if a&&(self.circular(&r.node)||operator==Operator::Power||b&&operator==Operator::Multiply){self.numeric(l,self.circular(&r.node))?}
            if b&&(self.circular(&l.node)||operator==Operator::Power||!a&&operator==Operator::Divide||a&&operator==Operator::Multiply){self.numeric(r,self.circular(&l.node))?}
        }
        Ok(())
    }
    pub fn call(&mut self,function:Function,mut args:Vec<Value>,span:Span,name:Span)->Result<Value>{
        let arity=match function{
            Average|Median|Sum|Minimum|Maximum|StandardDeviation|Variance|Hypotenuse|GreatestCommonDivisor|LeastCommonMultiple=>None,
            Modulo|Power|AnyRoot|Logarithm|Combinations|Permutations=>Some(2),
            _=>Some(1)
        };
        if args.is_empty()||arity.is_some_and(|n|args.len()!=n){return Err(error(Reason::Syntax,span))}
        if args.iter().any(|a|a.moment()||a.kind()==Kind::Part){return Err(incompatible(span))}
        let mut angle=None;
        let mut units=vec![];
        let shape=match function{
            Sine|Cosine|Tangent|Cotangent|Secant|Cosecant=>{
                let a=args.first_mut().ok_or_else(||incompatible(span))?;
                if a.plain(){self.open_angle(a,name,None,None)?}
                if !a.angle(){return Err(incompatible(span))}
                Shape::default()
            }
            _ if returns_angle(function)=>{
                if args.iter().any(|v|!v.plain()){return Err(incompatible(span))}
                let id=self.preferred_angle(name,None,None,false);
                angle=Some(UnitFactor::new(&id,1,name));
                Shape::of(Kind::Angle)
            }
            SquareRoot|CubeRoot|Power|AnyRoot=>{
                let a=args.first_mut().ok_or_else(||incompatible(span))?;
                if a.shape.point{return Err(incompatible(span))}
                if a.kind()==Kind::Angle{self.numeric(a,false)?}
                let shape=a.shape.clone();
                let power=match function{
                    SquareRoot=>integer(2),CubeRoot=>integer(3),
                    _=>args.get(1).filter(|a|a.plain()).and_then(|a|a.node.folded()).ok_or_else(||incompatible(span))?
                };
                if shape.kind==Kind::Number{Shape::default()}else{
                    let raised=if function==Power{power}else{Fraction::one().checked_div(&power).ok_or_else(||incompatible(span))?};
                    shape.raised(&raised)
                }
            }
            Absolute|Re|Im|Conjugate|Truncate|Floor|Ceiling|Round|Average|Median|Sum|Minimum|Maximum|StandardDeviation|Variance|Hypotenuse|Modulo=>{
                if matches!(function,Truncate|Floor|Ceiling|Round)&&let Some(v)=args.first_mut()&&v.kind()==Kind::Angle{self.numeric(v,false)?}
                let first=args.first().ok_or_else(||incompatible(span))?;
                if args.iter().any(|v|v.shape.dim!=first.shape.dim){return Err(incompatible(span))}
                let shape=first.shape.clone();
                units=first.units.clone();
                if let Some(id)=args.iter().find(|a|a.angle()).and_then(|v|v.units.first()).map(|f|f.id.clone()){
                    for arg in &mut args{
                        if arg.plain(){let end=arg.span().end;self.open_angle(arg,Span{start:end,end},Some(&id),None)?}
                    }
                }
                if function==Variance{shape.raised(&integer(2))}else{shape}
            }
            _=>{
                if args.iter().any(|a|!a.plain()){return Err(incompatible(span))}
                Shape::default()
            }
        };
        let weight=args.iter().map(|a|a.weight).sum();
        let height=args.iter().map(|a|a.height).max().unwrap_or_default();
        let mut v=Value::new(Expr::Call(function,args.into_iter().map(|v|*v.node).collect(),angle),span,shape).sized(height,weight)?;
        v.units=units;Ok(v)
    }
}
fn returns_angle(f:Function)->bool{
    matches!(f,ArcSine|ArcCosine|ArcTangent|ArcCotangent|ArcSecant|ArcCosecant|Argument)
}
