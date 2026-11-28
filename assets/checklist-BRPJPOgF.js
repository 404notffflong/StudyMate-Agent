function r(e){let o=0,t=0;for(const n of e)for(const c of n.checklist)t++,c.done&&o++;return{done:o,total:t,percent:t===0?0:o===t?100:Math.min(99,Math.round(100*o/t))}}export{r as c};
