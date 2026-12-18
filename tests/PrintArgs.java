package local.zm.plus;
public final class PrintArgs {
    public static void main(String[] args){
        for (String arg:Profiles.command("tpws",Integer.parseInt(args[0]),Integer.parseInt(args[1]),args.length>2 ? Integer.parseInt(args[2]) : 0))
            System.out.println(arg);
    }
}
