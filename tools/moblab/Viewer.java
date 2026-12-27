package moblab;

import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.List;
import java.util.concurrent.*;
import javax.swing.*;
import static moblab.Assets.*;

final class Viewer {
    static Viewer open;
    final Assets assets;
    final JFrame frame=new JFrame("Moblab");
    final JLabel image=new JLabel("",SwingConstants.CENTER),status=new JLabel("  Loading");
    final JComboBox<String> mob=new JComboBox<>(),clip=new JComboBox<>();
    final JButton play=new JButton("Pause");
    final JSlider scrub=new JSlider(0,1000,0);
    final JCheckBox dark=new JCheckBox("Night");
    final Timer timer=new Timer(67,e->tick());
    double yaw=35,pitch=12,zoom=1,seconds,length=1;
    int mx,my;
    long lastTick,lastLoad;
    boolean playing=true,busy,dirty=true,setting;
    Preview preview;
    Camera camera;
    String lastName="",lastClip="";
    Rig previous;

    static String show(Assets assets,JsonObject args) throws IOException {
        require(!GraphicsEnvironment.isHeadless(),"The server needs a desktop session");
        List<String> names=assets.names();
        require(!names.isEmpty(),"No creatures in this checkout");
        String selected=str(args,"mob",names.getFirst());
        Rig rig=assets.rig(selected,"");
        String animation=rig.animation(args);
        rig.duration(animation);
        SwingUtilities.invokeLater(()->{
            if(open!=null) { open.timer.stop(); open.frame.dispose(); }
            open=new Viewer(assets,names,selected,animation);
        });
        return "Opening "+selected+" | drag to turn, wheel to zoom";
    }

    Viewer(Assets assets,List<String> names,String selected,String animation) {
        this.assets=assets;
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            public void windowClosed(WindowEvent e) { timer.stop(); if(open==Viewer.this) open=null; }
        });
        names.forEach(mob::addItem);
        mob.setSelectedItem(selected);
        clip.addItem(animation);
        mob.addActionListener(e->{
            if(setting) return;
            setting=true;
            clip.removeAllItems();
            setting=false;
            seconds=0; dirty=true;
        });
        clip.addActionListener(e->{ if(!setting) { seconds=0; dirty=true; } });
        dark.addActionListener(e->dirty=true);
        play.addActionListener(e->{ playing=!playing; play.setText(playing?"Pause":"Play"); });
        scrub.addChangeListener(e->{
            if(!setting) { seconds=length*scrub.getValue()/1000.; dirty=true; }
        });
        MouseAdapter turn=new MouseAdapter() {
            public void mousePressed(MouseEvent e) { mx=e.getX(); my=e.getY(); }
            public void mouseDragged(MouseEvent e) {
                yaw+=(e.getX()-mx)*.6;
                pitch=Math.clamp(pitch+(e.getY()-my)*.6,-90,90);
                mx=e.getX(); my=e.getY(); dirty=true;
            }
            public void mouseWheelMoved(MouseWheelEvent e) {
                zoom=Math.clamp(zoom*Math.pow(1.1,-e.getWheelRotation()),.25,5); dirty=true;
            }
        };
        image.addMouseListener(turn); image.addMouseMotionListener(turn); image.addMouseWheelListener(turn);
        image.setOpaque(true); image.setBackground(new Color(0x202b39));
        image.setPreferredSize(new Dimension(660,560));
        JPanel top=new JPanel(); top.add(mob); top.add(clip); top.add(dark); top.add(play);
        JPanel bottom=new JPanel(new BorderLayout()); bottom.add(scrub); bottom.add(status,BorderLayout.SOUTH);
        frame.add(top,BorderLayout.NORTH); frame.add(image); frame.add(bottom,BorderLayout.SOUTH);
        frame.pack(); frame.setLocationByPlatform(true); frame.setVisible(true);
        lastTick=System.nanoTime(); timer.start();
    }
    void tick() {
        long now=System.nanoTime();
        Moblab.last=now;
        if(playing && !scrub.getValueIsAdjusting()) seconds=(seconds+(now-lastTick)*1e-9)%length;
        lastTick=now;
        if(busy || (frame.getState()&Frame.ICONIFIED)!=0) return;
        boolean reload=dirty || now-lastLoad>650_000_000;
        if(!playing && !reload) return;
        int size=Math.clamp(Math.min(image.getWidth(),image.getHeight()),128,800);
        String name=(String)mob.getSelectedItem(),animation=(String)clip.getSelectedItem();
        JsonObject o=new JsonObject();
        o.addProperty("mob",name);
        if(animation!=null) o.addProperty("animation",animation);
        o.addProperty("size",size); o.addProperty("pitch",pitch); o.addProperty("zoom",zoom);
        o.addProperty("yaw",yaw); o.addProperty("dark",dark.isSelected());
        if(reload) lastLoad=now;
        double time=seconds;
        boolean change=dirty;
        dirty=false; busy=true;
        try {
            Moblab.workers.execute(()->{
                try {
                    if(reload || preview==null || !name.equals(lastName) || preview.size!=size) {
                        assets.checked.clear();
                        preview=new Preview(assets,o,false);
                    }
                    Rig rig=preview.rigs.getFirst();
                    String mix=rig.animation(o);
                    boolean updated=previous!=rig || !mix.equals(lastClip);
                    if(change || updated || camera==null || preview.size!=size) {
                        camera=new Camera(o,str(o,"yaw","35"));
                        for(int i=0;i<=6;i++) camera.fit(preview.geometry(preview.duration*i/6,camera));
                    }
                    previous=rig; lastName=name; lastClip=mix;
                    BufferedImage result=preview.render(time,camera,camera.span(),size,size).image;
                    double duration=preview.duration;
                    SwingUtilities.invokeLater(()->{
                        busy=false;
                        if(dirty) return;
                        setting=true;
                        if(updated) {
                            clip.removeAllItems();
                            clip.addItem("rest");
                            if(!rig.clips.containsKey("move.walk")) clip.addItem("walk");
                            rig.clips.keySet().forEach(clip::addItem);
                            if(((DefaultComboBoxModel<String>)clip.getModel()).getIndexOf(mix)<0) clip.addItem(mix);
                            clip.setSelectedItem(mix);
                        }
                        length=duration;
                        if(!scrub.getValueIsAdjusting()) scrub.setValue((int)(1000*time/length));
                        image.setIcon(new ImageIcon(result));
                        status.setText(fmt("  %.2f / %.2f s     %.0f° yaw   %.0f° pitch     Drag to turn, scroll to zoom",time,length,yaw,pitch));
                        setting=false;
                    });
                } catch(Exception | StackOverflowError e) {
                    SwingUtilities.invokeLater(()->{ busy=false; status.setText("  "+Moblab.reason(e)); });
                }
            });
        } catch(RejectedExecutionException e) { busy=false; dirty=true; }
    }
}
