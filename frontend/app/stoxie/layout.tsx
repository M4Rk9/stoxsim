import type {ReactNode} from "react";
import {PRIVATE_PAGE_METADATA} from "../seo";
export const metadata={...PRIVATE_PAGE_METADATA,title:"Stoxie — Market news"};
export default function Layout({children}:{children:ReactNode}){return children;}
