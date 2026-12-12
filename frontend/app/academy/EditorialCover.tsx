"use client";
import Image from "next/image";
import {useState} from "react";
import covers from "./covers.json";
import styles from "../components/Education.module.css";
type Cover=(typeof covers)[keyof typeof covers];
export default function EditorialCover({slug,hero=false}:{slug:string;hero?:boolean}){
 const cover=(covers as Record<string,Cover>)[slug];
 const [failed,setFailed]=useState(false);
 if(!cover)return null;
 return <figure className={hero?styles.editorialHero:styles.editorialCover}>
 {!failed&&<Image src={cover.url} alt={cover.caption} width={cover.width} height={cover.height} sizes={hero?"(max-width: 720px) 100vw, 720px":"(max-width: 620px) 100vw, 420px"} onError={()=>setFailed(true)}/>}
 <figcaption>{cover.caption} · <a href={cover.source} target="_blank" rel="noopener noreferrer">{cover.author}</a> · <a href={cover.licenseUrl} target="_blank" rel="noopener noreferrer">{cover.license}</a>{failed?" · Image unavailable; view original source.":""}</figcaption>
 </figure>
}
