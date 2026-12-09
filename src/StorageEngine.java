import java.util.concurrent.ConcurrentHashMap;

//responsible for managing data in storage
public class StorageEngine {
    private final ConcurrentHashMap<String,String>store=new ConcurrentHashMap<>();
    public void set(String key, String value){
        store.put(key, value);
    }
    public String get(String key){
        return store.get(key);
    }
    public boolean del(String key){
        return store.remove(key)!=null;
    }
    public long incr(String key){
        String update= store.compute(key,(k,old)-> {
            long current = old == null ? 0 : parseWholeNumber(old);
            return Long.toString(Math.addExact(current, 1));
        });

        return Long.parseLong(update);
    }
    private static long parseWholeNumber(String text){
        long num=Long.parseLong(text);
        if(!Long.toString(num).equals(text)){
            throw new NumberFormatException("not in plain form: " + text);
        }
        return num;
    }
}
