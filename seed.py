# Invented data only: 60 trips, 8 charges, settings, places.
import gzip,json
t0=1796000000
trips=[dict(id=i+1,cloudId=f"T{i}",vehicleId="car-1",startTs=t0+i*9000,endTs=t0+i*9000+1500,distanceKm=10+i,kwh=round(1.7+i*.2,2),temp=5.0,startLat=0.1,startLon=0.1,endLat=0.2,endLon=0.2,category=["PRIVATE","TAX","BUSINESS"][i%3],kwhEstimated=i%5==0) for i in range(60)]
charges=[dict(id=i+1,vehicleId="car-1",startTs=t0+i*70000,endTs=t0+i*70000+9000,socStart=30.0,socEnd=80.0,kwh=23.0,pricePerKwh=.31,priceManual=i==2,dc=i==3,source="level") for i in range(8)]
s=lambda t,v:{"t":t,"v":v}
settings={"brand":s("s","peugeot"),"country":s("s","DE"),"language":s("s","ENGLISH"),"theme":s("s","LIGHT"),"charge_limit":s("i",80),"electricity_price":s("f",.31),"dc_price":s("f",.59),"ac_price":s("f",.49),"evcc_on":s("b",True),"evcc_url":s("s","http://192.0.2.5:7070"),"pref_networks":s("set",["Net A","Net B"]),"nav_app":s("s","com.waze"),"vehicle":s("s","car-1"),"merge_pause":s("i",10),"image_index":s("i",2),"charge_flap":s("s","0.8,0.4;0.84,0.4;0.84,0.5;0.8,0.5"),"drive_wheels":s("s",""),"units_chosen":s("b",True)}
places=json.dumps([dict(id="h",kind="HOME",address="Street 1",detail="Town",lat=.1,lon=.1),dict(id="c",kind="CUSTOM",name="Gym",address="Street 2",detail="Town",lat=.2,lon=.2)])
kv=[dict(key="my_places",value=places,updatedAt=t0),dict(key="note:1",value="x",updatedAt=t0)]
b=dict(format="plumen-backup",version=1,created=t0+600000,app="0.3.8-beta.16",settings=settings,trips=trips,charges=charges,kv=kv)
gzip.open("seed.plumen","wt").write(json.dumps(b))
