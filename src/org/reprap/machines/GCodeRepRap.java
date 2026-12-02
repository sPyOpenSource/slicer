package org.reprap.machines;

/*
 * TODO: To do's:
 * 
 * TODO: fixup warmup segments GCode (forgets to turn on extruder) 
 * TODO: fixup all the RR: println commands 
 * TODO: find a better place for the code. You cannot even detect a layer change without hacking now. 
 * TODO: read Zach's GCode examples to check if I messed up. 
 * TODO: make GCodeWriter a subclass of NullCartesian, so I don't have to fix code all over the place.
 */

import org.reprap.Extruder;
import org.reprap.Preferences;
import org.reprap.comms.GCode;
import org.reprap.utilities.Debug;
import org.reprap.devices.GCodeExtruder;
import org.reprap.geometry.LayerRules;
import org.reprap.geometry.polygons.Point2D;

import java.io.IOException;
import java.io.PrintStream;
import java.util.Date;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.text.SimpleDateFormat;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 *
 */
public class GCodeRepRap extends GenericRepRap {
	
    /**
     * our class to send gcode instructions
     */
    GCode gcode;

    /**
     * @param stage
     * @throws Exception
     */
    public GCodeRepRap(Stage stage) throws Exception {
        super(stage);

        gcode = new GCode();
        String s = "M110";
        if(Debug.d())
            s += " ; Reset the line numbers";
        gcode.queue(s);

        loadExtruders();

        forceSelection = true;
    }

    @Override
    public void loadMotors()
    {

    }
	
    @Override
    public void loadExtruders() throws Exception
    {
        try
        {
            int extruderCount = Preferences.loadGlobalInt("NumberOfExtruders");
            extruders = new GCodeExtruder[extruderCount];
        } catch (IOException e)
        {
            Debug.e(e.toString());
        }
        //extruders = new GCodeExtruder[2];

        super.loadExtruders();
    }

    @Override
    public Extruder extruderFactory(int count)
    {
        return new GCodeExtruder(gcode, count, this);
    }

    private void qFeedrate(double feedrate) throws Exception
    {
        if(currentFeedrate == feedrate)
            return;
        String s = "G1 F" + feedrate;
        if(Debug.d())
            s += " ; feed for start of next move";
        gcode.queue(s);
        currentFeedrate = feedrate;		
    }
	
	private void qXYMove(double x, double y, double feedrate) throws Exception
	{
            double dx = x - currentX;
            double dy = y - currentY;

            double extrudeLength = extruders[extruder].getDistance(Math.sqrt(dx * dx + dy * dy));
            String se = "";

            if(extrudeLength > 0)
            {
                if(extruders[extruder].getReversing())
                    extrudeLength = -extrudeLength;
                extruders[extruder].getExtruderState().add(extrudeLength);
                if(extruders[extruder].get5D())
                {
                    if(Preferences.loadGlobalBool("ExtrusionRelative"))
                        se = " E" + round(extrudeLength, 3);
                    else
                        se = " E" + round(extruders[extruder].getExtruderState().length(), 3);
                }
            }

            double xyFeedrate = round(extruders[extruder].getFastXYFeedrate(), 1);

            if(xyFeedrate < feedrate && Math.abs(extrudeLength) > Preferences.tiny())
            {
                Debug.d("GCodeRepRap().qXYMove: extruding feedrate (" + feedrate + ") exceeds maximum (" + xyFeedrate + ").");
                feedrate = xyFeedrate;
            }

            if(getExtruder().getMaxAcceleration() <= 0)
                qFeedrate(feedrate);


            if(dx == 0.0 && dy == 0.0)
            {
                if(currentFeedrate != feedrate)
                    qFeedrate(feedrate);
                return;
            }


            String s = "G1 ";

            if (dx != 0)
                s += "X" + x;
            if (dy != 0)
                s += " Y" + y;

            s += se;

            if (currentFeedrate != feedrate)
            {
                s += " F" + feedrate;
                currentFeedrate = feedrate;
            }

            if(Debug.d())
                s += " ;horizontal move";
            gcode.queue(s);
            currentX = x;
            currentY = y;
	}
	
	private void qZMove(double z, double feedrate) throws Exception
	{
		// note we set the feedrate whether we move or not
		double zFeedrate = round(getMaxFeedrateZ(), 1);
		
		if(zFeedrate < feedrate)
		{
			Debug.d("GCodeRepRap().qZMove: feedrate (" + feedrate + ") exceeds maximum (" + zFeedrate + ").");
			feedrate = zFeedrate;
		}
		
		if(getMaxZAcceleration() <= 0)
			qFeedrate(feedrate);
		
		double dz = z - currentZ;
		
		if(dz == 0.0)
			return;
		
		double extrudeLength;
		
		String s = "G1 Z" + z;

		extrudeLength = extruders[extruder].getDistance(dz);

		if(extrudeLength > 0)
		{
			if(extruders[extruder].getReversing())
				extrudeLength = -extrudeLength;
			extruders[extruder].getExtruderState().add(extrudeLength);
			if(extruders[extruder].get5D())
			{
				if(Preferences.loadGlobalBool("ExtrusionRelative"))
					s += " E" + round(extrudeLength, 3);
				else
					s += " E" + round(extruders[extruder].getExtruderState().length(), 3);
			}
		}
		
		if (currentFeedrate != feedrate)
		{
			s += " F" + feedrate;
			currentFeedrate = feedrate;
		}
		
		if(Debug.d())
			s += " ;z move";
		gcode.queue(s);
		currentZ = z;	
	}

	/* (non-Javadoc)
	 * @see org.reprap.Printer#moveTo(double, double, double, boolean, boolean)
	 */
        @Override
	public void moveTo(double x, double y, double z, double feedrate, boolean startUp, boolean endUp) throws Exception
	{
            if (isCancelled())
                    return;

            try
            {
		if(x > Preferences.loadGlobalDouble("WorkingX(mm)") || x < 0)
		{
			Debug.e("Attempt to move x to " + x + " which is outside [0, " + Preferences.loadGlobalDouble("WorkingX(mm)") + "]");
			x = Math.max(0, Math.min(x, Preferences.loadGlobalDouble("WorkingX(mm)")));
		}
		if(y > Preferences.loadGlobalDouble("WorkingY(mm)") || y < 0)
		{
			Debug.e("Attempt to move y to " + y + " which is outside [0, " + Preferences.loadGlobalDouble("WorkingY(mm)") + "]");
			y = Math.max(0, Math.min(y, Preferences.loadGlobalDouble("WorkingY(mm)")));
		}
		if(z > Preferences.loadGlobalDouble("WorkingZ(mm)") || z < 0)
		{
			Debug.d("Attempt to move z to " + z + " which is outside [0, " + Preferences.loadGlobalDouble("WorkingZ(mm)") + "]");
			z = Math.max(0, Math.min(z, Preferences.loadGlobalDouble("WorkingZ(mm)")));
		}
            } catch (IOException e)
            {}

		x = round(x, 2);
		y = round(y, 2);
		z = round(z, 4);
		feedrate = round(feedrate, 1);
		
		double dx = x - currentX;
		double dy = y - currentY;
		double dz = z - currentZ;
		
		if (dx == 0.0 && dy == 0.0 && dz == 0.0)
			return;
		
		// This should either be a Z move or an XY move, but not all three
		
		boolean  zMove = dz != 0;
		boolean xyMove = dx != 0 || dy != 0;
		
		if(zMove && xyMove)
			Debug.d("GcodeRepRap.moveTo(): attempt to move in X|Y and Z simultaneously: (x, y, z) = (" + 
					currentX + "->" + x + ", " + 
					currentY + "->" + y + ", " +
					currentZ + "->" + z + ", " +
					")");

		double zFeedrate = round(getMaxFeedrateZ(), 1);
		
		double liftIncrement = extruders[extruder].getLift();  //extruders[extruder].getExtrusionHeight()/2;
		double liftedZ = round(currentZ + liftIncrement, 4);

		//go up first?
		if (startUp)
		{
			qZMove(liftedZ, zFeedrate);
			qFeedrate(feedrate);
		}
		
		if(dz > 0)
		{
			if(zMove)
				qZMove(z, feedrate);
			if(xyMove)
				qXYMove(x, y, feedrate);
		} else {
			if(xyMove)
				qXYMove(x, y, feedrate);
			if(zMove)
				qZMove(z, feedrate);			
		}
		
		if(endUp && !startUp)
		{
			qZMove(liftedZ, zFeedrate);
			qFeedrate(feedrate);			
		}
		
		if(!endUp && startUp)
		{
			qZMove(liftedZ - liftIncrement, zFeedrate);
			qFeedrate(feedrate);			
		}		
		super.moveTo(x, y, z, feedrate, startUp, endUp);
	}
	
    /**
     * make a single, usually non-building move (between plots, or zeroing an axis etc.)
     * @param x
     * @param y
     * @param z
     * @param feedrate
     * @param really
     */
    @Override
	public void singleMove(double x, double y, double z, double feedrate, boolean really)
	{
		double x0 = getX();
		double y0 = getY();
		double z0 = getZ();
		x = round(x, 2);
		y = round(y, 2);
		z = round(z, 4);
		double dx = x - x0;
		double dy = y - y0;
		double dz = z - z0;
		
		boolean  zMove = dz != 0;
		boolean xyMove = dx != 0 || dy != 0;
		
		if(zMove && xyMove)
			Debug.d("GcodeRepRap.singleMove(): attempt to move in X|Y and Z simultaneously: (x, y, z) = (" + x + ", " + y + ", " + z + ")");
		
		if(!really)
		{
			currentX = x;
			currentY = y;
			currentZ = z;
			currentFeedrate = feedrate;
			return;
		}
		
		try 
		{
			if(!Preferences.loadGlobalBool("RepRapAccelerations"))
			{
				moveTo(x, y, z, feedrate, false, false);
				return;
			} 
		} catch (Exception e1) 
		{
			 Logger.getLogger(GCodeRepRap.class.getName()).log(Level.SEVERE, null, e1);
		}
		
		try
		{
			if(xyMove && getExtruder().getMaxAcceleration() <= 0)
			{
				moveTo(x, y, z, feedrate, false, false);
				return;
			}

			if(xyMove)
			{
				double s = Math.sqrt(dx*dx + dy*dy);

				VelocityProfile vp = new VelocityProfile(s, getExtruder().getSlowXYFeedrate(), 
						feedrate, getExtruder().getSlowXYFeedrate(), getExtruder().getMaxAcceleration());
				switch(vp.flat())
				{
				case 0:
					qFeedrate(feedrate);
					moveTo(x, y, z0, feedrate, false, false);
					break;
					
				case 1:
					qFeedrate(getExtruder().getSlowXYFeedrate());
					moveTo(x0 + dx*vp.s1()/s, y0 + dy*vp.s1()/s, z0, vp.v(), false, false);
					moveTo(x, y, z0, getExtruder().getSlowXYFeedrate(), false, false);
					break;
					
				case 2:
					qFeedrate(getExtruder().getSlowXYFeedrate());
					moveTo(x0 + dx*vp.s1()/s, y0 + dy*vp.s1()/s, z0, feedrate, false, false);
					moveTo(x0 + dx*vp.s2()/s, y0 + dy*vp.s2()/s, z0, feedrate, false, false);
					moveTo(x, y, z0, getExtruder().getSlowXYFeedrate(), false, false);
					break;
					
				default:
					Debug.e("GCodeRepRap.singleMove(): dud VelocityProfile XY flat value.");	
				}
			}

			if(zMove)
			{
				VelocityProfile vp = new VelocityProfile(Math.abs(dz), getSlowZFeedrate(), 
						feedrate, getSlowZFeedrate(), getMaxZAcceleration());
				double s = 1;
				if(dz < 0)
					s = -1;
				switch(vp.flat())
				{
				case 0:
					qFeedrate(feedrate);
					moveTo(x0, y0, z, feedrate, false, false);
					break;
					
				case 1:
					qFeedrate(getSlowZFeedrate());
					moveTo(x0, y0, z0 + s*vp.s1(), vp.v(), false, false);
					moveTo(x0, y0, z, getSlowZFeedrate(), false, false);
					break;
					
				case 2:
					qFeedrate(getSlowZFeedrate());
					moveTo(x0, y0, z0 + s*vp.s1(), feedrate, false, false);
					moveTo(x0, y0, z0 + s*vp.s2(), feedrate, false, false);
					moveTo(x0, y0, z, getSlowZFeedrate(), false, false);
					break;
					
				default:
					Debug.e("GCodeRepRap.singleMove(): dud VelocityProfile Z flat value.");	
				}				
			}
		} catch (Exception e)
		{
			Logger.getLogger(GCodeRepRap.class.getName()).log(Level.SEVERE, null, e);
		}
	}

	/* (non-Javadoc)
	 * @see org.reprap.Printer#printTo(double, double, double)
	 */
        @Override
	public void printTo(double x, double y, double z, double feedrate, boolean stopExtruder, boolean closeValve) throws Exception
	{
		moveTo(x, y, z, feedrate, false, false);
		
		if(stopExtruder)
			getExtruder().stopExtruding();
		if(closeValve)
			getExtruder().setValve(false);
	}
	
	/* (non-Javadoc)
	 * @see org.reprap.Printer#dispose()
	 */
        @Override
	public void dispose() {
		// TODO: fix this to be more flexible
		super.dispose();
	}
	
    /**
     * Go to the finish point
     * @param lc
     */
	public void moveToFinish(LayerRules lc)
	{

	}

	/* (non-Javadoc)
	 * @see org.reprap.Printer#initialise()
	 */
    @Override
	public void startRun(LayerRules lc) throws Exception
	{	
		// If we are printing from a file, that should contain all the headers we need.
		if(gcode.buildingFromFile())
			return;
		
		gcode.startRun();
		
		gcode.queue("; GCode generated by RepRap Java Host Software");
		Date myDate = new Date();
		SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd:HH-mm-ss");
		String myDateString = sdf.format(myDate);
		gcode.queue("; Created: " + myDateString);
		gcode.queue(";#!RECTANGLE: " + lc.getBox() + ", height: " + lc.getMachineZMAx());
		if(Debug.d())
			gcode.queue("; Prologue:");
		gcode.copyFile(Preferences.getProloguePath());
		if(Debug.d())
			gcode.queue("; ------");
		currentX = 0;
		currentY = 0;
		currentZ = 0;
		currentFeedrate = -100; // Force it to set the feedrate at the start
		
		forceSelection = true;  // Force it to set the extruder to use at the start
				
		try {
			super.startRun(lc);
		} catch (Exception E) {
			Debug.d("Initialization error: " + E.toString());
                        Logger.getLogger(GCodeRepRap.class.getName()).log(Level.SEVERE, null, E);
		}
	}
	
    @Override
	public void startingLayer(LayerRules lc) throws Exception
	{
		currentFeedrate = -1;  // Force it to set the feedrate
		gcode.startingLayer(lc);
		if(lc.getReversing())
			gcode.queue(";#!LAYER: " + (lc.getMachineLayer()) + "/" + (lc.getMachineLayerMax() - 1));
		super.startingLayer(lc);
	}
	
    @Override
	public void finishedLayer(LayerRules lc) throws Exception
	{
		super.finishedLayer(lc);
		gcode.finishedLayer(lc);
	}
	
	/* (non-Javadoc)
	 * @see org.reprap.Printer#terminate(LayerRules layerRules)
	 */
    @Override
	public void terminate(LayerRules lc) throws Exception
	{
		gcode.startingEpilogue(lc);
		
		int topLayer = lc.realTopLayer();
		try
		{
			// Fan off
			Point2D p = lc.getLastPoint(topLayer);
			currentX = round(p.x(),2);
			currentY = round(p.y(),2);
			currentZ = round(lc.getLayerZ(topLayer),1);
			moveToFinish(lc);
			
			if(Debug.d())
				gcode.queue("; Epilogue:");
			gcode.copyFile(Preferences.getEpiloguePath());
			if(Debug.d())
				gcode.queue("; ------");

		} catch(Exception e){
                    Logger.getLogger(GCodeRepRap.class.getName()).log(Level.SEVERE, null, e);
		}
		//write/close our file/serial port
		gcode.finish(lc);
	}

    @Override
	public void home() throws Exception 
	{
		String s = "G28";
		if(Debug.d())
			s += " ; go home";
		gcode.queue(s);

		extruders[extruder].zeroExtrudedLength(true);
		super.home();
	}
	
	private void delay(long millis, boolean fastExtrude, boolean really) throws Exception
	{
		double extrudeLength = getExtruder().getDistanceFromTime(millis);
		
		String s;
		
		if(extrudeLength > 0)
		{
			if(extruders[extruder].get5D())
			{
				double fr;
				if(fastExtrude)
					fr = getExtruder().getFastEFeedrate();
				else
					fr = getExtruder().getFastXYFeedrate();

				currentFeedrate = fr;
				// Fix the value for possible feedrate change
				extrudeLength = getExtruder().getDistanceFromTime(millis);
				
				if(getExtruder().getFeedDiameter() > 0)
				{
					fr = fr*getExtruder().getExtrusionHeight()*getExtruder().getExtrusionSize()/
						(getExtruder().getFeedDiameter()*getExtruder().getFeedDiameter()*Math.PI/4);
				}
				
				fr = round(fr, 1);
				
				if(really)
				{
					currentFeedrate = 0; // force it to output feedrate
					qFeedrate(fr);
				}
			}

			if(extruders[extruder].getReversing())
				extrudeLength = -extrudeLength;
				
			extruders[extruder].getExtruderState().add(extrudeLength);
			
			
			if(extruders[extruder].get5D())
			{
				if(Preferences.loadGlobalBool("ExtrusionRelative"))
					s = "G1 E" + round(extrudeLength, 3);
				else
					s = "G1 E" + round(extruders[extruder].getExtruderState().length(), 3);
				if(Debug.d())
				{
					if(extruders[extruder].getReversing())
						s += " ; extruder retraction";
					else
						s += " ; extruder dwell";
				}
				double fr;
				if(Preferences.loadGlobalBool("RepRapAccelerations"))
					fr = getExtruder().getSlowXYFeedrate();
				else
					fr = getExtruder().getFastXYFeedrate();
				if(really)
				{
					gcode.queue(s);
					qFeedrate(fr);
				} else
					currentFeedrate = fr;
				return;
			}
		}
		
		s = "G4 P" + millis;
		if(Debug.d())
			s += " ; delay";
		gcode.queue(s);
	}
	
    /**
     * Are we paused?
     * @return
     */
    @Override
    public boolean isPaused()
    {
            return gcode.isPaused();
    }
	
	/**
	 * Get X, Y, Z and E (if supported) coordinates in an array
	 * @return
	 * @throws Exception 
	 */
    @Override
	public double[] getCoordinates() throws Exception
	{
		String s = "M114";
		if(Debug.d())
			s += " ; get coordinates";
		gcode.queue(s);
		double [] result = new double[4];
		result[0] = gcode.getX();
		result[1] = gcode.getY();
		result[2] = gcode.getZ();
		result[3] = gcode.getE();
		return result;
	}
	
	/**
	 * Get the RepRap's SD card (if any) online
	 */
	public void initialiseSD()
	{
		String s = "M21";
		if(Debug.d())
			s += " ; Initialise SD card";
		try {
			gcode.queue(s);
		} catch (Exception e) {
			Debug.e("GCodeRepRap.initialiseSD() has thrown:");
			Logger.getLogger(GCodeRepRap.class.getName()).log(Level.SEVERE, null, e);
		}		
	}
	
	/**
	 * Get the file list from the machine's SD card
	 * @return
	 */
    @Override
	public String[] getSDFiles()
	{
		initialiseSD();
		String s = "M20";
		if(Debug.d())
			s += " ; get file list";
		try {
			gcode.queue(s);
		} catch (Exception e) {
			Debug.e("GCodeRepRap.getSDFiles() has thrown:");
			Logger.getLogger(GCodeRepRap.class.getName()).log(Level.SEVERE, null, e);
		}
		return gcode.getSDFileNames();	
	}
	
	/**
	 * Turn the fan on
	 */
    @Override
	public void fanOn()
	{
		String s = "M106 S255";
		if(Debug.d())
			s += " ; fan on";
		try {
			gcode.queue(s);
		} catch (Exception e) {
			Debug.e("GCodeRepRap.fanOn() has thrown:");
			Logger.getLogger(GCodeRepRap.class.getName()).log(Level.SEVERE, null, e);
		}
	}
	
	/**
	 * Turn the fan off
	 */
    @Override
	public void fanOff()
	{
		String s = "M106 S0";
		if(Debug.d())
			s += " ; fan off";
		try {
			gcode.queue(s);
		} catch (Exception e) {
			Debug.e("GCodeRepRap.fanOff() has thrown:");
			Logger.getLogger(GCodeRepRap.class.getName()).log(Level.SEVERE, null, e);
		}
	}
	
	/**
	 * Print a file on the SD card
	 * @param filename
	 */
    @Override
	public boolean printSDFile(String filename)
	{
		if(filename == null)
			return false;
		if(filename.length() <= 0)
			return false;
		String s = "M23 " + filename;
		if(Debug.d())
			s += " ; Send SD name to print";
		try {
			gcode.queue(s);
		} catch (Exception e) {
			Debug.e("GCodeRepRap.printSDFile() has thrown:");
			Logger.getLogger(GCodeRepRap.class.getName()).log(Level.SEVERE, null, e);
			return false;
		}
		s = "M24";
		if(Debug.d())
			s += " ; Start print from SD";
		try {
			gcode.queue(s);
		} catch (Exception e) {
			Debug.e("GCodeRepRap.printSDFile() has thrown:");
			Logger.getLogger(GCodeRepRap.class.getName()).log(Level.SEVERE, null, e);
			return false;
		}
		return true;
	}
	
	/**
	 * Get X, Y, Z and E (if supported) coordinates in an array
	 * @return
	 * @throws Exception 
	 */
    @Override
	public double[] getZeroError() throws Exception
	{
		String s = "M117";
		if(Debug.d())
			s += " ; get error coordinates";
		gcode.queue(s);
		double [] result = new double[4];
		result[0] = gcode.getX();
		result[1] = gcode.getY();
		result[2] = gcode.getZ();
		result[3] = gcode.getE();
		return result;
	}

	/* (non-Javadoc)
	 * @see org.reprap.Printer#homeToZeroX()
	 */
    @Override
	public void homeToZeroX() throws Exception {
		String s = "G28 X0";
		if(Debug.d())
			s += " ; set x 0";
		gcode.queue(s);
		super.homeToZeroX();
	}

	/* (non-Javadoc)
	 * @see org.reprap.Printer#homeToZeroY()
	 */
    @Override
	public void homeToZeroY() throws Exception {
		// Assume extruder is off...
		String s = "G28 Y0";
		if(Debug.d())
			s += " ; set y 0";
		gcode.queue(s);
		super.homeToZeroY();
	}
	
    @Override
	public void homeToZeroXYE(boolean really) throws Exception
	{
		if(XYEAtZero)
			return;
		if(really)
		{
			homeToZeroX();
			homeToZeroY();
		} else {
			currentX = 0;
			currentY = 0;
		}
		int extruderNow = extruder;
		for(int i = 0; i < extruders.length; i++)
		{
			selectExtruder(i, really, false, null);
			extruders[i].zeroExtrudedLength(really);
		}
		selectExtruder(extruderNow, really, false, null);
		XYEAtZero = true;
		super.homeToZeroXYE(really);
	}

	/* (non-Javadoc)
	 * @see org.reprap.Printer#homeToZeroY()
	 */
    @Override
	public void homeToZeroZ() throws Exception {
		String s = "G28 Z0";
		if(Debug.d())
			s += " ; set z 0";
		gcode.queue(s);
		super.homeToZeroZ();
	}
	
	public static double round(double c, double d)
	{
		double power = Math.pow(10.0, d);
		
		return Math.round(c*power)/power;
	}
	
    @Override
	public void waitTillNotBusy() throws IOException {}

	//TODO: make this work normally.
    @Override
	public void stopMotor() throws Exception
	{
		getExtruder().stopExtruding();
	}
	
	//TODO: make this work normally.
    @Override
	public void stopValve() throws Exception
	{
		getExtruder().setValve(false);
	}
	
    /**
     * All machine dwells and delays are routed via this function, rather than 
     * calling Thread.sleep - this allows them to generate the right G codes (G4) etc.The RS232/USB etc comms system doesn't use this - it sets its own delays.
     * 
     * @param milliseconds
     * @param fastExtrude
     * @param really
     * @throws Exception 
     */
    @Override
	public void machineWait(double milliseconds, boolean fastExtrude, boolean really) throws Exception
	{
		if(milliseconds <= 0)
			return;
		delay((long)milliseconds, fastExtrude, really);
	}
	
	/**
	 * Wait until the GCodeWriter has exhausted its buffer.
	 */
    @Override
	public void waitWhileBufferNotEmpty()
	{
	}
	
    @Override
	public void slowBuffer()
	{
		gcode.slowBufferThread();
	}
	
    @Override
	public void speedBuffer()
	{
		gcode.speedBufferThread();
	}
	
	/**
	 * Load a GCode file to be made.
	 * @return the name of the file
	 */
    @Override
	public String loadGCodeFileForMaking()
	{
		super.loadGCodeFileForMaking();
		String name = gcode.loadGCodeFileForMaking();
		if (name == null) {
			return null;
		}
                
                Scene scene = gcode.buildScene();
                Platform.runLater(() -> {
                    stage.setScene(scene);
                });
                return name;
	}
	
    /**
     * Set an output file
     * @param fileRoot
     * @return
     */
    @Override
    public String setGCodeFileForOutput(String fileRoot)
    {
        return gcode.setGCodeFileForOutput(getTopDown(), fileRoot);
    }
	
	/**
	 * If a file replay is being done, do it and return true
	 * otherwise return false.
	 * @return
	 */
    @Override
	public Thread filePlay()
	{
		return gcode.filePlay();
	}
	
	/**
	 * Stop the printer building.
	 * This _shouldn't_ also stop it being controlled interactively.
	 */
    @Override
	public void pause()
	{
		gcode.pause();
	}
	
	/**
	 * Resume building.
	 *
	 */
    @Override
	public void resume()
	{
		gcode.resume();
	}
		
	/**
	 * Tell the printer class it's Z position.  Only to be used if
	 * you know what you're doing...
	 * @param z
	 */
    @Override
	public void setZ(double z)
	{
		currentZ = round(z, 4);
	}
	
    @Override
	public void selectExtruder(int materialIndex, boolean really, boolean update, Point2D next) throws Exception
	{
		int oldPhysicalExtruder = getExtruder().getPhysicalExtruderNumber();
		Extruder oldExtruder = getExtruder();
		int newPhysicalExtruder = extruders[materialIndex].getPhysicalExtruderNumber();
		double y = 0;
		boolean shield = Preferences.loadGlobalBool("Shield");
		Point2D purge;
		
		if(newPhysicalExtruder != oldPhysicalExtruder || forceSelection)
		{
			if(really)
			{
				oldExtruder.stopExtruding();
				super.selectExtruder(materialIndex, true, update, next);
				if(update)physicalExtruderUsed[newPhysicalExtruder] = true;
				getExtruder().stopExtruding(); // Make sure we are off
				
				if(shield)
				{
					// At this point this software thinks we have the next extruder, but the GCodes haven't got that yet
					// Move the old head to the purge start point for the new head
					
					purge = layerRules.getPurgeEnd(true, 0);
					singleMove(purge.x(), purge.y(), currentZ, getFastXYFeedrate(), true);
					currentX = purge.x();
					currentY = purge.y();
				}
				
				// Now tell the GCodes to select the new extruder and stabilise all temperatures
				
				String s = "T" + newPhysicalExtruder;
				if(Debug.d())
					s += " ; select new extruder";
				gcode.queue(s);
				
				
				if(shield)
				{
					// Plot the purge pattern with the new extruder
					
					printStartDelay(true);
					getExtruder().setExtrusion(getExtruder().getExtruderSpeed(), false);
					
					purge = layerRules.getPurgeEnd(false, 0);
					singleMove(purge.x(), purge.y(), currentZ, getExtruder().getFastXYFeedrate(), true);
					currentX = purge.x();
					currentY = purge.y();
					
					purge = layerRules.getPurgeEnd(false, 1);
					singleMove(purge.x(), purge.y(), currentZ, getExtruder().getFastXYFeedrate(), true);
					currentX = purge.x();
					currentY = purge.y();
					
					purge = layerRules.getPurgeEnd(true, 1);
					singleMove(purge.x(), purge.y(), currentZ, getExtruder().getFastXYFeedrate(), true);
					currentX = purge.x();
					currentY = purge.y();
					
					purge = layerRules.getPurgeEnd(true, 2);
					singleMove(purge.x(), purge.y(), currentZ, getExtruder().getFastXYFeedrate(), true);
					currentX = purge.x();
					currentY = purge.y();
					
					purge = layerRules.getPurgeEnd(false, 2);
					singleMove(purge.x(), purge.y(), currentZ, getExtruder().getFastXYFeedrate(), true);
					currentX = purge.x();
					currentY = purge.y();
					
					printEndReverse();
					getExtruder().stopExtruding();
					getExtruder().setValve(false);
				}
			}
			forceSelection = false;
		}
		super.selectExtruder(materialIndex, true, update, next); // just to make sure
	}
	
	
	/**
	 * Set the bed temperature. This value is given
	 * in centigrade, i.e. 100 equals 100 centigrade. 
	 * @param temperature The temperature of the extruder in centigrade
	 * @throws Exception 
	 */
    @Override
	public void setBedTemperature(double temperature) throws Exception
	{
		super.setBedTemperature(temperature);
		String s = "M140 S" + temperature;
		if(Debug.d())
			s += " ; set bed temperature and return";
		gcode.queue(s);
	}
	
	/**
	 * Return the current temperature of the bed
	 * @return
	 * @throws Exception 
	 */
    @Override
	public double getBedTemperature() throws Exception
	{ 
		String s = "M105";
		if(Debug.d())
			s += " ; get temperature";
		gcode.queue(s);
		return gcode.getBTemp();
	}
	
	/**
	 * Wait till the entire machine is ready to print.  That is that such things as
	 * extruder and bed temperatures are at the values set and stable.
	 * @throws Exception 
	 */
    @Override
	public void stabilise() throws Exception
	{
		String s = "M116";
		if(Debug.d())
			s += " ; wait for stability then return";
		gcode.queue(s);
	}
	
	/**
	 * Force the output stream to be some value - use with caution
	 * @param fos
	 */
    @Override
	public void forceOutputFile(PrintStream fos)
	{
		gcode.forceOutputFile(fos);
	}
	
	/**
	 * Return the name if the gcode file
	 * @return
	 */
    @Override
	public String getOutputFilename()
	{
		return gcode.getOutputFilename();
	}
	
}
