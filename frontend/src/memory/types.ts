import type {FragmentForm,FragmentConversionForm,TopicForm} from '../services/api';
export interface FragmentDraft {id?:string;form:FragmentForm;date:string;files:File[];existingPhotos:number;initial:string;attempt?:{uncertain:boolean}}
export interface ConversionDraft {id:string;form:FragmentConversionForm;initial:string;attempt?:{uncertain:boolean}}
export interface TopicDraft {id?:string;form:TopicForm;initial:string;attempt?:{uncertain:boolean}}
