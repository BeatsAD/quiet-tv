package home.quiet.tv;

import java.util.ArrayList;
import java.util.List;

/** Working order of the available Dock items. The stored order can also contain unavailable apps. */
final class DockOrderDraft {
    private final ArrayList<String> saved;
    final ArrayList<String> items;
    private int origin=-1;

    DockOrderDraft(List<String> ids){
        saved=new ArrayList<>(ids);
        items=new ArrayList<>(ids);
    }
    boolean moving(){return origin>=0;}
    void begin(int index){origin=index;}
    boolean move(int from,int to){
        if(!moving()||to<0||to>=items.size()||from==to)return false;
        items.add(to,items.remove(from));
        return true;
    }
    int cancel(){
        int previous=origin;
        items.clear();items.addAll(saved);origin=-1;
        return previous;
    }
    boolean changed(){return !items.equals(saved);}
    void accept(){saved.clear();saved.addAll(items);origin=-1;}

    // Fill only the positions being edited, including any beyond the display limit.
    ArrayList<String> merge(List<String> raw,List<String> available){
        if(!saved.equals(available))return null;
        ArrayList<String> result=new ArrayList<>(raw);
        int index=0;
        for(int i=0;i<raw.size()&&index<saved.size();i++){
            if(raw.get(i).equals(saved.get(index)))result.set(i,items.get(index++));
        }
        return index==items.size()?result:null;
    }
}
