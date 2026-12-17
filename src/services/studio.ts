import { getToken } from "./authService";
import { API_BASE_URL } from "../constants/config";

export interface Stage { name:string; status:string; log?:string; start:number; end?:number }
export interface Build {
  id:string; workflowRunId:string|null; parentId:string|null; restoredFrom:string|null; number:number|null; status:string;
  created:string; finished:string|null; prompt:string; summary:string; generator:string;
  stages:string; changed:string|null; specification:string|null; attempts:number; allowance:number; tokens:number;
}
export interface Submission { id:string; workflowRunId:string|null; status:string; authorizationRequired:boolean }
async function request(project:string, path:string, body?:object, signal?:AbortSignal) {
  const response=await fetch(API_BASE_URL+"/projects/"+project+"/builds"+path,{
    method:body?"POST":"GET",signal,cache:"no-store",credentials:"omit",
    headers:{"Content-Type":"application/json",Authorization:"Bearer "+getToken()},
    body:body?JSON.stringify(body):undefined
  });
  if(!response.ok) {
    const error=await response.json().catch(()=>null);
    throw new Error(error?.message||"Application build unavailable.");
  }
  return response;
}
export async function readBuild<T>(project:string,path="",signal?:AbortSignal):Promise<T> {
  return (await request(project,path,undefined,signal)).json();
}
export async function submitBuild(project:string,prompt:string,parent:string|null=null,restore:string|null=null,ai=false,mode:"AGENTS"|"RULES"="RULES"):Promise<Submission> {
  return (await request(project,"",{prompt,parent,restore,ai,mode})).json();
}
export async function authorizeBuild(project:string,id:string) {
  return (await request(project,"/"+id+"/authorize",{approveRemote:true})).json() as Promise<Submission>;
}
export async function resumeFrontend(project:string,id:string):Promise<Submission> {
  return (await request(project,"/"+id+"/resume-frontend",{})).json();
}
export async function cancelBuild(project:string,id:string) {
  await request(project,"/"+id+"/cancel",{});
}
export async function downloadBuild(project:string,name:string,version:Build) {
  const response=await request(project,"/"+version.id+"/zip");
  const url=URL.createObjectURL(await response.blob());
  const a=document.createElement("a");
  a.href=url;
  a.download=name.replace(/[^a-z0-9_-]/gi,"-")+"-v1."+((version.number??1)-1)+".zip";
  a.click();
  window.setTimeout(()=>URL.revokeObjectURL(url),5000);
}

export async function startReview(project:string,prompt:string,parent:string|null=null,policy?:"NATIVE"|"AIS"):Promise<Submission> {
  return (await request(project,"/reviews",{prompt,parent,policy})).json();
}
export async function reviewDecision(project:string,path:string,body:object) {
  return (await request(project,path,body)).json();
}
export async function reviewAvailable(signal:AbortSignal):Promise<boolean> {
  const response=await fetch(API_BASE_URL+"/projects/review-availability",{headers:{Authorization:"Bearer "+getToken()},signal});
  return response.ok && (await response.json()).enabled===true;
}

export interface ReviewSummary {build:string;status:string;stage:string;number:number;state:string}
export function reviewSummary(project:string,workflow:string) {
  return readBuild<ReviewSummary[]>(project,"/reviews/summary?workflow="+encodeURIComponent(workflow));
}
